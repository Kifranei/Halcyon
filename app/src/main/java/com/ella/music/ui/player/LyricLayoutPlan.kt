package com.ella.music.ui.player

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.toDisplayWords
import com.ella.music.data.model.toPronunciationWords
import com.ella.music.data.parser.isRtlText
import kotlin.math.ceil
import kotlin.math.max

/** Shared row breaks for measured words, readings, static text and hit targets. */
internal data class LayoutPlan(val rows: List<IntRange>, val widths: List<Int>, val baselines: List<Int> = emptyList())

/** Platform-neutral text measurement descriptor shared by Compose (PR2) and Canvas/Poster (PR3). */
internal data class MeasuredTextStyle(
    val fontSizeSp: Float,
    val lineHeightSp: Float = fontSizeSp * 1.18f,
    val isBold: Boolean = false,
    val letterSpacingSp: Float = 0f
)

/** Platform measurement abstraction: Compose uses [ComposeLyricTextMeasurer], Canvas/Poster uses TextPaint. */
internal interface LyricTextMeasurer {
    fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun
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
    val layoutResult: TextLayoutResult? = null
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
    val seekStartMs: Long = startMs ?: 0L,
    val sustainEndMs: Long? = if (sustainEligible) endMs else null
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
    private val cache = HashMap<Pair<String, MeasuredTextStyle>, MeasuredRun>()

    override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun {
        val key = text to style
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
            style = targetStyle.copy(color = androidx.compose.ui.graphics.Color.Unspecified, shadow = null),
            softWrap = false,
            maxLines = 1
        )
        val run = MeasuredRun(
            widthPx = result.size.width.toFloat(),
            heightPx = result.size.height.toFloat(),
            baselinePx = result.firstBaseline,
            isRtl = text.isRtlText(),
            visibleCenterX = result.visibleTextCenterX(),
            layoutResult = result
        )
        cache[key] = run
        return run
    }
}

private data class PlacedPronSource(
    val text: String,
    val startMs: Long?,
    val endMs: Long?
)

private data class LayoutUnitEntry(
    val sourcePartIndex: Int,
    val from: Int,
    val until: Int,
    val text: String,
    val startMs: Long?,
    val endMs: Long?,
    val seekStartMs: Long,
    val sustainEligible: Boolean,
    val sustainEndMs: Long?,
    val primaryRun: MeasuredRun,
    val rubyRuns: List<Pair<com.ella.music.data.model.LyricRubyPart, MeasuredRun>>,
    val pronRuns: List<Pair<PlacedPronSource, MeasuredRun>>,
    val widthPx: Int
)

private val layoutGraphemeRegex = Regex("\\X")

/**
 * Splits a single overwide multi-line unit into row-sized chunks without breaking grapheme
 * clusters (and preferring whitespace/legal boundaries for Latin phrases). Whole-phrase Ruby
 * and inline pronunciation runs are partitioned cumulatively by `round(k * M / N)` so no
 * syllable is dropped or duplicated, preserving every syllable's authored timestamps.
 */
private fun splitOverwideLayoutUnit(
    sourcePartIndex: Int,
    part: TimedTextPart,
    lineStartMs: Long,
    availableWidthPx: Float,
    trailingAttachedWidthPx: Float = 0f,
    primaryStyle: MeasuredTextStyle,
    rubyList: List<Pair<com.ella.music.data.model.LyricRubyPart, MeasuredRun>>,
    pronList: List<Pair<PlacedPronSource, MeasuredRun>>,
    sustainEligible: Boolean,
    measurer: LyricTextMeasurer
): List<LayoutUnitEntry> {
    val cleanText = part.text.trimEnd('\r', '\n')
    val baseUnits = staticLyricLayoutUnits(cleanText)
    val subUnits = buildList {
        baseUnits.forEach { token ->
            val tokenW = measurer.measureRun(token.trimEnd('\r', '\n', ' '), primaryStyle).widthPx
            if (tokenW <= availableWidthPx || token.length <= 1) {
                add(token)
            } else {
                val clusters = layoutGraphemeRegex.findAll(token).map { it.value }.toList()
                if (clusters.size > 1) addAll(clusters) else add(token)
            }
        }
    }
    if (subUnits.size <= 1) {
        val run = measurer.measureRun(cleanText, primaryStyle)
        val rubyW = rubyList.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val pronW = pronList.sumOf { it.second.widthPx.toDouble() }.toFloat()
        return listOf(
            LayoutUnitEntry(
                sourcePartIndex = sourcePartIndex,
                from = part.from,
                until = part.until,
                text = cleanText,
                startMs = part.startMs,
                endMs = part.endMs,
                seekStartMs = part.startMs ?: lineStartMs,
                sustainEligible = sustainEligible,
                sustainEndMs = if (sustainEligible) part.endMs else null,
                primaryRun = run,
                rubyRuns = rubyList,
                pronRuns = pronList,
                widthPx = ceil(maxOf(run.widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)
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
            val fitBodyW = measurer.measureRun(candidateText.trimEnd(' '), primaryStyle).widthPx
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
        val chunkRun = measurer.measureRun(chunkText.trimEnd(' '), primaryStyle)
        val rEnd = sliceEnd(weights[chosenEnd], rubyCount, isLast = isLastChunk).coerceIn(rStart, rubyCount)
        val pEnd = sliceEnd(weights[chosenEnd], pronCount, isLast = isLastChunk).coerceIn(pStart, pronCount)
        val chunkRuby = rubyList.subList(rStart, rEnd)
        val chunkPron = pronList.subList(pStart, pEnd)
        val rubyW = chunkRuby.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val pronW = chunkPron.sumOf { it.second.widthPx.toDouble() }.toFloat()
        val chunkW = ceil(maxOf(chunkRun.widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)

        val pStartMs = part.startMs
        val pEndMs = part.endMs
        val chunkStartMs: Long?
        val chunkEndMs: Long?
        if (pStartMs != null && pEndMs != null) {
            val dur = (pEndMs - pStartMs).coerceAtLeast(0L)
            chunkStartMs = pStartMs + (dur * weights[startSub]) / totalWeight
            chunkEndMs = if (isLastChunk) pEndMs else pStartMs + (dur * weights[chosenEnd]) / totalWeight
        } else {
            chunkStartMs = null
            chunkEndMs = null
        }

        result += LayoutUnitEntry(
            sourcePartIndex = sourcePartIndex,
            from = part.from + cumChars[startSub],
            until = part.from + cumChars[chosenEnd],
            text = chunkText,
            startMs = chunkStartMs,
            endMs = chunkEndMs,
            seekStartMs = part.startMs ?: lineStartMs,
            sustainEligible = false,
            sustainEndMs = null,
            primaryRun = chunkRun,
            rubyRuns = chunkRuby,
            pronRuns = chunkPron,
            widthPx = chunkW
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
        line: LyricLine,
        maxWidthPx: Float,
        style: LyricRenderStyle,
        measurer: LyricTextMeasurer,
        singleLine: Boolean = false,
        textAlign: TextAlign = TextAlign.Start
    ): VocalLayoutPlan {
        val effectivePrimarySp = if (line.isBackground) {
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

        val parts: List<TimedTextPart> = if (line.parts.isNotEmpty()) {
            line.parts
        } else {
            val units = staticLyricLayoutUnits(line.text)
            var cursor = 0
            units.map { unit ->
                val start = cursor
                cursor += unit.length
                TimedTextPart(
                    from = start,
                    until = cursor,
                    text = unit,
                    startMs = null,
                    endMs = null
                )
            }
        }
        if (parts.isEmpty()) {
            return VocalLayoutPlan(
                lineId = line.id,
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

        val lineRtl = line.text.isRtlText()
        val displayWords = line.toDisplayWords()
        val pronWords = line.toPronunciationWords()
        val alignedInlinePron = if (style.showPronunciation && style.pronunciationAligned &&
            displayWords.isNotEmpty() && pronWords.isNotEmpty()
        ) {
            alignedRubyWords(displayWords, pronWords, 25L)
        } else {
            null
        }
        val fallbackInlineRubies = if (alignedInlinePron == null &&
            style.showPronunciation && style.pronunciationAligned &&
            !line.hasExplicitRuby && !line.pronunciation.isNullOrBlank() && displayWords.isNotEmpty()
        ) {
            rubiesForTimedWords(
                words = displayWords,
                pronunciationWords = pronWords,
                pronunciation = line.pronunciation.orEmpty()
            )
        } else {
            null
        }

        val primaryRuns = parts.map { part ->
            measurer.measureRun(part.text.trimEnd('\r', '\n'), primaryMeasuredStyle)
        }
        val rubyMeasurements = parts.map { part ->
            if (style.showRuby && part.ruby.isNotEmpty()) {
                part.ruby.map { rubyPart ->
                    rubyPart to measurer.measureRun(rubyPart.text, rubyMeasuredStyle)
                }
            } else {
                emptyList()
            }
        }
        val inlinePronMeasurements = parts.mapIndexed { index, part ->
            val matched = alignedInlinePron?.getOrNull(index).orEmpty()
            if (matched.isNotEmpty()) {
                matched.map { word ->
                    PlacedPronSource(word.text, word.startMs, word.endMs) to measurer.measureRun(word.text, rubyMeasuredStyle)
                }
            } else {
                val fallbackText = fallbackInlineRubies?.getOrNull(index).orEmpty()
                if (fallbackText.isNotBlank()) {
                    // Keep fallback inline pronunciation untimed so faux-word-timing controls it.
                    listOf(
                        PlacedPronSource(
                            text = fallbackText,
                            startMs = null,
                            endMs = null
                        ) to measurer.measureRun(fallbackText, rubyMeasuredStyle)
                    )
                } else {
                    emptyList()
                }
            }
        }

        val unitEntries = if (singleLine || maxWidthPx <= 0f) {
            parts.mapIndexed { index, part ->
                val rubyW = rubyMeasurements[index].sumOf { it.second.widthPx.toDouble() }.toFloat()
                val pronW = inlinePronMeasurements[index].sumOf { it.second.widthPx.toDouble() }.toFloat()
                val cellW = ceil(maxOf(primaryRuns[index].widthPx, rubyW, pronW)).toInt().coerceAtLeast(0)
                val startMs = part.startMs
                val endMs = part.endMs
                val durationMs = if (startMs != null && endMs != null) (endMs - startMs).coerceAtLeast(0L) else 0L
                val sustainEligible = startMs != null && durationMs >= style.sustainThresholdMs
                LayoutUnitEntry(
                    sourcePartIndex = index,
                    from = part.from,
                    until = part.until,
                    text = part.text.trimEnd('\r', '\n'),
                    startMs = startMs,
                    endMs = endMs,
                    seekStartMs = startMs ?: line.timeMs,
                    sustainEligible = sustainEligible,
                    sustainEndMs = if (sustainEligible) endMs else null,
                    primaryRun = primaryRuns[index],
                    rubyRuns = rubyMeasurements[index],
                    pronRuns = inlinePronMeasurements[index],
                    widthPx = cellW
                )
            }
        } else {
            val availableWidthPx = maxWidthPx.coerceAtLeast(1f)
            buildList {
                parts.forEachIndexed { index, part ->
                    val rubyList = rubyMeasurements[index]
                    val pronList = inlinePronMeasurements[index]
                    val bodyW = primaryRuns[index].widthPx
                    val rubyW = rubyList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    val pronW = pronList.sumOf { it.second.widthPx.toDouble() }.toFloat()
                    val cellW = ceil(maxOf(bodyW, rubyW, pronW)).toInt().coerceAtLeast(0)
                    val startMs = part.startMs
                    val endMs = part.endMs
                    val durationMs = if (startMs != null && endMs != null) (endMs - startMs).coerceAtLeast(0L) else 0L
                    val sustainEligible = startMs != null && durationMs >= style.sustainThresholdMs
                    if (cellW <= availableWidthPx) {
                        add(
                            LayoutUnitEntry(
                                sourcePartIndex = index,
                                from = part.from,
                                until = part.until,
                                text = part.text.trimEnd('\r', '\n'),
                                startMs = startMs,
                                endMs = endMs,
                                seekStartMs = startMs ?: line.timeMs,
                                sustainEligible = sustainEligible,
                                sustainEndMs = if (sustainEligible) endMs else null,
                                primaryRun = primaryRuns[index],
                                rubyRuns = rubyList,
                                pronRuns = pronList,
                                widthPx = cellW
                            )
                        )
                    } else {
                        var trailingAttachedW = 0f
                        for (nextIdx in (index + 1) until parts.size) {
                            val prevT = parts[nextIdx - 1].text
                            val nextT = parts[nextIdx].text
                            if (nextT.isEmpty()) continue
                            val firstCh = nextT.first()
                            if (firstCh in "，。！？、；：,.!?;:)]}）】」』" && prevT.isNotEmpty()) {
                                val nBodyW = primaryRuns[nextIdx].widthPx
                                val nRubyW = rubyMeasurements[nextIdx].sumOf { it.second.widthPx.toDouble() }.toFloat()
                                val nPronW = inlinePronMeasurements[nextIdx].sumOf { it.second.widthPx.toDouble() }.toFloat()
                                trailingAttachedW += ceil(maxOf(nBodyW, nRubyW, nPronW)).toFloat()
                            } else {
                                break
                            }
                        }
                        addAll(
                            splitOverwideLayoutUnit(
                                sourcePartIndex = index,
                                part = part,
                                lineStartMs = line.timeMs,
                                availableWidthPx = availableWidthPx,
                                trailingAttachedWidthPx = trailingAttachedW,
                                primaryStyle = primaryMeasuredStyle,
                                rubyList = rubyList,
                                pronList = pronList,
                                sustainEligible = sustainEligible,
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
                // Always allow wrapping between internal chunks produced from the same overwide unit.
                if (unitEntries[i].sourcePartIndex == unitEntries[i - 1].sourcePartIndex) {
                    arr[i] = true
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

        rowRanges.forEachIndexed { rowIndex, range ->
            val rowUnits = range.toList()
            val rowWidth = rowUnits.sumOf { unitWidths[it] }.toFloat()
            maxRowWidth = max(maxRowWidth, rowWidth)

            val maxRubyHeight = rowUnits.maxOfOrNull { idx ->
                unitEntries[idx].rubyRuns.maxOfOrNull { it.second.heightPx } ?: 0f
            } ?: 0f
            val maxInlinePronHeight = rowUnits.maxOfOrNull { idx ->
                unitEntries[idx].pronRuns.maxOfOrNull { it.second.heightPx } ?: 0f
            } ?: 0f
            val maxBodyHeight = rowUnits.maxOfOrNull { idx -> unitEntries[idx].primaryRun.heightPx } ?: 0f
            val maxBodyBaseline = rowUnits.maxOfOrNull { idx -> unitEntries[idx].primaryRun.baselinePx } ?: maxBodyHeight

            val aboveHeight = maxRubyHeight + if (!style.pronunciationBelow) maxInlinePronHeight else 0f
            val belowHeight = if (style.pronunciationBelow) maxInlinePronHeight else 0f
            val rowHeight = aboveHeight + maxBodyHeight + belowHeight

            val effectiveRowContainerWidth = if (singleLine || maxWidthPx <= 0f) rowWidth else maxWidthPx
            val rowStartX = when (textAlign) {
                TextAlign.Center -> ((effectiveRowContainerWidth - rowWidth) / 2f).coerceAtLeast(0f)
                TextAlign.End -> (effectiveRowContainerWidth - rowWidth).coerceAtLeast(0f)
                else -> 0f
            }

            // Place blocks in visual order: RTL rows lay units from right to left.
            val orderedUnits = if (lineRtl) rowUnits.asReversed() else rowUnits
            var xCursor = rowStartX
            val firstBlockIndex = blocks.size
            val bodyTop = yCursor + aboveHeight

            orderedUnits.forEach { entryIndex ->
                val entry = unitEntries[entryIndex]
                val run = entry.primaryRun
                val cellWidth = entry.widthPx.toFloat()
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
                    rubyList.map { (rubyPart, rRun) ->
                        val rTop = yCursor + (maxRubyHeight - rRun.heightPx)
                        val rBounds = Rect(rx, rTop, rx + rRun.widthPx, rTop + rRun.heightPx)
                        rx += rRun.widthPx
                        PlacedAnnotationRun(
                            text = rubyPart.text,
                            bounds = rBounds,
                            baselinePx = rTop + rRun.baselinePx,
                            isRtl = rRun.isRtl,
                            startMs = rubyPart.startMs,
                            endMs = rubyPart.endMs,
                            layoutResult = rRun.layoutResult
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
                    pronList.map { (pWord, pRun) ->
                        val pBounds = Rect(px, pronBaseTop, px + pRun.widthPx, pronBaseTop + pRun.heightPx)
                        px += pRun.widthPx
                        PlacedAnnotationRun(
                            text = pWord.text,
                            bounds = pBounds,
                            baselinePx = pronBaseTop + pRun.baselinePx,
                            isRtl = pRun.isRtl,
                            startMs = pWord.startMs,
                            endMs = pWord.endMs,
                            layoutResult = pRun.layoutResult
                        )
                    }
                } else {
                    emptyList()
                }

                blocks += PlacedWordBlock(
                    partIndex = entry.sourcePartIndex,
                    rowIndex = rowIndex,
                    text = entry.text,
                    bounds = bodyBounds,
                    baselinePx = bodyTop + run.baselinePx,
                    isRtl = run.isRtl,
                    startMs = entry.startMs,
                    endMs = entry.endMs,
                    sustainEligible = entry.sustainEligible,
                    rubyRuns = placedRuby,
                    inlinePronunciationRuns = placedPron,
                    layoutResult = run.layoutResult,
                    seekStartMs = entry.seekStartMs,
                    sustainEndMs = entry.sustainEndMs
                )

                if (entry.startMs != null && !line.isOpeningMetadata) {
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
            val charStart = unitEntries[range.first].from
            val charEnd = (unitEntries[range.last].until - 1).coerceAtLeast(charStart)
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
            lineId = line.id,
            totalWidthPx = totalWidth,
            totalHeightPx = yCursor,
            primaryTopPx = 0f,
            primaryBottomPx = yCursor,
            rows = rows,
            blocks = blocks,
            wordTargets = hitTargets,
            pronunciationInlineAligned = alignedInlinePron != null || fallbackInlineRubies != null
        )
    }

    fun buildSweepPlan(
        line: LyricLine,
        layout: VocalLayoutPlan,
        fauxWordTimingEnabled: Boolean
    ): VocalSweepPlan {
        com.ella.music.player.LyricRenderMetrics.trajectoryBuilt()
        val effectiveLine = if (fauxWordTimingEnabled && !line.hasExplicitWordTiming && line.hasTiming) {
            line.withPlayerFauxWordTiming()
        } else {
            line
        }
        val fauxParts = effectiveLine.parts

        val bodySegments = mutableListOf<SweepSegment>()
        val bodyStatic = mutableListOf<Rect>()
        val rubySegments = mutableListOf<SweepSegment>()
        val rubyStatic = mutableListOf<Rect>()
        val pronSegments = mutableListOf<SweepSegment>()
        val pronStatic = mutableListOf<Rect>()

        layout.blocks.forEachIndexed { blockIndex, block ->
            val bodyStart = when {
                line.hasExplicitWordTiming -> block.startMs
                fauxWordTimingEnabled && line.hasTiming -> block.startMs ?: fauxParts.getOrNull(block.partIndex)?.startMs ?: line.timeMs
                else -> null
            }
            val bodyEnd = when {
                line.hasExplicitWordTiming -> block.endMs
                fauxWordTimingEnabled && line.hasTiming -> block.endMs ?: fauxParts.getOrNull(block.partIndex)?.endMs ?: line.endMs
                else -> null
            }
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

            // Ruby group is checked independently from the body:
            // - Any authored timing in this word's Ruby group -> keep real times regardless of faux toggle.
            // - Completely untimed Ruby group -> static when faux is OFF, evenly split over owning word when ON.
            val rubyHasAnyTiming = block.rubyRuns.any { it.startMs != null || it.endMs != null }
            if (block.rubyRuns.isNotEmpty()) {
                if (rubyHasAnyTiming) {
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
                } else if (fauxWordTimingEnabled && bodyStart != null && bodyEnd != null && bodyEnd >= bodyStart) {
                    val count = block.rubyRuns.size
                    val span = (bodyEnd - bodyStart).coerceAtLeast(0L)
                    block.rubyRuns.forEachIndexed { runIdx, ruby ->
                        val rStart = bodyStart + (span * runIdx) / count
                        val rEnd = if (runIdx == count - 1) bodyEnd else bodyStart + (span * (runIdx + 1)) / count
                        rubySegments += SweepSegment(
                            bounds = ruby.bounds,
                            rtl = ruby.isRtl,
                            fromMs = rStart.toDouble(),
                            untilMs = rEnd.coerceAtLeast(rStart).toDouble(),
                            blockIndex = blockIndex,
                            rowIndex = block.rowIndex,
                            runIndex = runIdx
                        )
                    }
                } else {
                    block.rubyRuns.forEach { rubyStatic += it.bounds }
                }
            }

            // Inline pronunciation group is checked independently from the body as well.
            val pronHasAnyTiming = block.inlinePronunciationRuns.any { it.startMs != null || it.endMs != null }
            if (block.inlinePronunciationRuns.isNotEmpty()) {
                if (pronHasAnyTiming) {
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
                } else if (fauxWordTimingEnabled && bodyStart != null && bodyEnd != null && bodyEnd >= bodyStart) {
                    val count = block.inlinePronunciationRuns.size
                    val span = (bodyEnd - bodyStart).coerceAtLeast(0L)
                    block.inlinePronunciationRuns.forEachIndexed { runIdx, pron ->
                        val pStart = bodyStart + (span * runIdx) / count
                        val pEnd = if (runIdx == count - 1) bodyEnd else bodyStart + (span * (runIdx + 1)) / count
                        pronSegments += SweepSegment(
                            bounds = pron.bounds,
                            rtl = pron.isRtl,
                            fromMs = pStart.toDouble(),
                            untilMs = pEnd.coerceAtLeast(pStart).toDouble(),
                            blockIndex = blockIndex,
                            rowIndex = block.rowIndex,
                            runIndex = runIdx
                        )
                    }
                } else {
                    block.inlinePronunciationRuns.forEach { pronStatic += it.bounds }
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
    if (allowed.count { it } > 122) return greedyBalancedTail(widths, allowed, forced, limit)
    val counts = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val lonely = IntArray(n + 1) { Int.MAX_VALUE / 2 }
    val costs = DoubleArray(n + 1) { Double.POSITIVE_INFINITY }
    val previous = IntArray(n + 1) { -1 }
    counts[0] = 0; lonely[0] = 0; costs[0] = 0.0
    for (end in 1..n) {
        if (!allowed[end]) continue
        for (start in end - 1 downTo 0) {
            val width = prefix[end] - prefix[start]
            if (width > limit && start < end - 1) break
            if (start < end - 1 && forced[start + 1]) break
            if (!allowed[start] || previous[start] < 0 && start != 0) continue
            val singleCharacter = if (texts.size == n) texts.subList(start,end).joinToString("").trim().codePointCount(0,
                texts.subList(start,end).joinToString("").trim().length) == 1 else false
            val orphan = if (end == n && start > 0 && (singleCharacter || width * 4 < limit)) 1 else 0
            val c = counts[start] + 1
            val l = lonely[start] + orphan
            val score = costs[start] + (limit - width).toDouble().let { it * it }
            if (c < counts[end] || c == counts[end] && (l < lonely[end] || l == lonely[end] && score < costs[end])) {
                counts[end] = c; lonely[end] = l; costs[end] = score; previous[end] = start
            }
        }
    }
    if (previous[n] < 0) return greedyBalancedTail(widths, allowed, forced, limit)
    val rows = mutableListOf<IntRange>()
    var end = n
    while (end > 0) { val start = previous[end]; rows += start until end; end = start }
    return rows.asReversed()
}

private fun greedyBalancedTail(widths: IntArray, allowed: BooleanArray, forced: BooleanArray, limit: Int): List<IntRange> {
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
            var left = 0L
            var best = Long.MAX_VALUE
            var cut = rows.last().first
            for (i in a + 1 until b) {
                left += widths[i - 1]
                val right = total - left
                if (allowed[i] && left <= limit && right <= limit && kotlin.math.abs(left - right) < best) {
                    best = kotlin.math.abs(left - right); cut = i
                }
            }
            rows[rows.lastIndex - 1] = a until cut
            rows[rows.lastIndex] = cut until b
        }
    }
    return rows
}
