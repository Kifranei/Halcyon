package com.ella.music.ui.player

import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import com.ella.music.data.parser.isKanjiOrHangul
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.roundToInt

/** Specialized lyric scenes retain their own palette while the normal player follows settings. */
internal val LocalKaraokeRainbowOverride = staticCompositionLocalOf<Boolean?> { null }

internal fun isInlineRubyPronunciation(text: String): Boolean {
    val compact = text.filterNot { it.isWhitespace() }
    if (compact.isEmpty()) return false
    if (compact.any { it.isAppleMusicLatinLetter() }) return false
    return compact.any { it.isAppleMusicKana() || it.isKanjiOrHangul() }
}

private fun Char.isAppleMusicKana(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.HIRAGANA || block == Character.UnicodeBlock.KATAKANA
}

internal fun appleMusicKaraokeLiftPx(
    wordLiftEnabled: Boolean,
    textSizePx: Float,
    progress: Float,
    wordLiftScale: Float = 1f
): Float = if (wordLiftEnabled) {
    maxOf(textSizePx * 0.06f, 5f) * progress * wordLiftScale.coerceIn(0f, 1f)
} else {
    0f
}

@Composable
internal fun TimedLyricText(
    prepared: PreparedVocalRenderModel,
    positionMs: Long,
    active: Boolean,
    style: TextStyle,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    wordLiftScale: Float = 1f,
    sustainThresholdMs: Int = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
    sustainGlowScale: Float = 1f,
    singleLine: Boolean = false,
    statusBarMarquee: Boolean = false,
    followWordFocus: Boolean = false,
    /**
     * When non-null this overrides the shared `lyric_unsung_opacity` setting for the dim fill of
     * not-yet-sung karaoke words. The floating desktop lyric passes its own opacity setting.
     */
    unsungAlpha: Float? = null,
    /** Duration-synced horizontal scroll for an overflowing single-line lyric (#727). */
    lineProgressScroll: Boolean = false,
    /**
     * Word-synced horizontal scroll for an overflowing single-line lyric (#815 ⑥-②): the line
     * holds its start until the sung word reaches the hold anchor, follows the sung word, and
     * stops once the line's right end is in view. Takes precedence over [lineProgressScroll].
     */
    wordFocusScroll: Boolean = false,
    rubyBelow: Boolean = false,
    rubyStyle: TextStyle? = null,
    showRuby: Boolean = true,
    outlineColor: Color? = null,
    outlineWidth: Float = 0f,
    glowColor: Color? = null,
    glowRadius: Float = 0f,
    positionClock: State<Long>? = null,
    onLayoutPlan: ((VocalLayoutPlan) -> Unit)? = null,
    onCanvasPositioned: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)? = null,
    renderStyle: LyricRenderStyle? = null,
    modifier: Modifier = Modifier
) {
    val text = prepared.text
    val textMeasurer = rememberTextMeasurer()
    val measureStyle = style.copy(color = Color.Unspecified, shadow = null)
    val density = LocalDensity.current
    val fontFamilyResolver = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    val resolvedTypeface = remember(
        fontFamilyResolver,
        measureStyle.fontFamily,
        measureStyle.fontWeight,
        measureStyle.fontStyle,
        measureStyle.fontSynthesis
    ) {
        fontFamilyResolver.resolve(
            measureStyle.fontFamily,
            measureStyle.fontWeight ?: androidx.compose.ui.text.font.FontWeight.Normal,
            measureStyle.fontStyle ?: androidx.compose.ui.text.font.FontStyle.Normal,
            measureStyle.fontSynthesis ?: androidx.compose.ui.text.font.FontSynthesis.All
        )
    }.value
    val lyricMeasurer = remember(textMeasurer, measureStyle, rubyStyle, density, resolvedTypeface) {
        ComposeLyricTextMeasurer(textMeasurer, measureStyle, rubyStyle)
    }

    val useUnifiedPlan = prepared.isBodyKaraoke ||
        prepared.hasExplicitRuby ||
        prepared.pronunciation is PreparedPronunciation.Inline ||
        prepared.segments.any { it.rubyRuns.isNotEmpty() || it.inlinePronRuns.isNotEmpty() }
    val positionState = positionClock ?: rememberUpdatedState(positionMs)

    // Pure untimed text with no explicit Ruby: render shaped whole-row static text via LyricLayoutEngine.layoutStaticRows.
    if (!useUnifiedPlan) {
        if (singleLine && wordFocusScroll) {
            WordFocusScrollViewport(
                positionMs = positionState,
                lineStartMs = prepared.timeMs,
                lineEndMs = prepared.endMs,
                spans = emptyList(),
                modifier = modifier
            ) {
                UntimedScrollableText(
                    text = text,
                    style = style,
                    outlineColor = outlineColor,
                    outlineWidth = outlineWidth,
                    glowColor = glowColor,
                    glowRadius = glowRadius
                )
            }
            return
        }
        if (singleLine && lineProgressScroll) {
            LineProgressScrollViewport(
                positionMs = positionState,
                lineStartMs = prepared.timeMs,
                lineEndMs = prepared.endMs,
                textAlign = style.textAlign,
                modifier = modifier
            ) {
                UntimedScrollableText(
                    text = text,
                    style = style,
                    outlineColor = outlineColor,
                    outlineWidth = outlineWidth,
                    glowColor = glowColor,
                    glowRadius = glowRadius
                )
            }
            return
        }
        val textModifier = Modifier
            .fillMaxWidth()
            .then(if (singleLine && statusBarMarquee) Modifier.basicMarquee() else Modifier)
        val textGlow = if (glowColor != null && glowRadius > 0f) {
            Shadow(
                color = glowColor.copy(alpha = glowColor.alpha * style.color.alpha),
                offset = Offset.Zero,
                blurRadius = glowRadius
            )
        } else null
        if (!singleLine) {
            val rowAlign = when (style.textAlign) {
                TextAlign.End -> Alignment.End
                TextAlign.Center -> Alignment.CenterHorizontally
                else -> Alignment.Start
            }
            val measuredStyle = remember(style.fontSize, style.lineHeight) {
                MeasuredTextStyle(
                    fontSizeSp = style.fontSize.value,
                    lineHeightSp = style.lineHeight.value
                )
            }
            val staticTextDirection = remember(text) {
                if (resolveParagraphIsRtl(text)) TextDirection.Rtl else TextDirection.Ltr
            }
            BoxWithConstraints(modifier = modifier) {
                val maxWidthPx = with(density) { maxWidth.toPx() }
                val staticRows = remember(text, maxWidthPx, measuredStyle, lyricMeasurer) {
                    LyricLayoutEngine.layoutStaticRows(
                        text = text,
                        maxWidthPx = maxWidthPx,
                        style = measuredStyle,
                        measurer = lyricMeasurer
                    )
                }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = rowAlign
                ) {
                    staticRows.forEach { rowText ->
                        val childModifier = Modifier.fillMaxWidth()
                        if (outlineColor != null && outlineWidth > 0f) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                BasicText(
                                    text = rowText,
                                    style = style.copy(
                                        color = outlineColor,
                                        drawStyle = Stroke(width = outlineWidth),
                                        shadow = null,
                                        textDirection = staticTextDirection
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}
                                )
                                BasicText(
                                    text = rowText,
                                    style = style.copy(
                                        shadow = textGlow,
                                        textDirection = staticTextDirection
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = childModifier
                                )
                            }
                        } else {
                            BasicText(
                                text = rowText,
                                style = style.copy(
                                    shadow = textGlow,
                                    textDirection = staticTextDirection
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                                modifier = childModifier
                            )
                        }
                    }
                }
            }
            return
        }
        if (outlineColor != null && outlineWidth > 0f) {
            Box(modifier = modifier) {
                BasicText(
                    text = text,
                    style = style.copy(color = outlineColor, drawStyle = Stroke(width = outlineWidth), shadow = null),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = textModifier
                )
                BasicText(
                    text = text,
                    style = style.copy(shadow = textGlow),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                    modifier = textModifier
                )
            }
        } else {
            BasicText(
                text = text,
                style = style.copy(shadow = textGlow),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                modifier = modifier.then(if (singleLine && statusBarMarquee) Modifier.basicMarquee() else Modifier)
            )
        }
        return
    }

    // Unified timed / explicit-Ruby rendering path driven directly by LyricLayoutEngine.layoutVocal
    // + VocalSweepPlan + LyricRenderStyle (zero per-word composable subtrees).
    val rainbowEnabled: Boolean
    val hdrHighlightEnabled: Boolean
    val sharedUnsungOpacity: Int
    if (renderStyle != null) {
        rainbowEnabled = LocalKaraokeRainbowOverride.current ?: renderStyle.rainbowEnabled
        hdrHighlightEnabled = renderStyle.hdrHighlightEnabled
        sharedUnsungOpacity = renderStyle.sharedUnsungOpacity
    } else {
        val visualStyle = rememberLyricVisualStylePreferences()
        rainbowEnabled = LocalKaraokeRainbowOverride.current ?: visualStyle.rainbowEnabled
        hdrHighlightEnabled = visualStyle.hdrHighlightEnabled
        sharedUnsungOpacity = visualStyle.sharedUnsungOpacity
    }
    val unsungDimAlpha = unsungAlpha?.coerceIn(0f, 1f) ?: (sharedUnsungOpacity / 100f)

    val effectiveInlinePron = prepared.pronunciation is PreparedPronunciation.Inline
    val effectiveRenderStyle = remember(
        renderStyle, style.fontSize, rubyStyle?.fontSize, showRuby,
        effectiveInlinePron, rubyBelow, sustainThresholdMs, wordLiftEnabled
    ) {
        val primarySp = style.fontSize.value.coerceAtLeast(1f)
        val rubyRatio = rubyStyle?.fontSize?.value?.let { (it / primarySp).coerceIn(0.25f, 0.8f) } ?: 0.40f
        (renderStyle ?: LyricRenderStyle()).copy(
            primarySizeSp = primarySp,
            fontScale = 1f,
            rubyScale = rubyRatio,
            showRuby = showRuby && rubyStyle != null,
            showPronunciation = effectiveInlinePron && rubyStyle != null,
            pronunciationAligned = effectiveInlinePron && rubyStyle != null,
            pronunciationBelow = rubyBelow,
            sustainThresholdMs = sustainThresholdMs,
            wordLiftEnabled = wordLiftEnabled
        )
    }
    val horizontalArrangement = when (style.textAlign) {
        TextAlign.End -> Arrangement.End
        TextAlign.Center -> Arrangement.Center
        else -> Arrangement.Start
    }
    val focusEntries = remember(prepared.segments, singleLine, wordFocusScroll) {
        if (singleLine && wordFocusScroll) {
            prepared.segments.mapIndexedNotNull { index, seg ->
                val timed = seg.timing as? SegmentTiming.Timed ?: return@mapIndexedNotNull null
                index to WordFocusSpan(timed.startMs, timed.endMs)
            }
        } else {
            emptyList()
        }
    }
    val focusSpans = remember(focusEntries) { focusEntries.map { it.second } }
    val focusSegmentToSlot = remember(focusEntries, prepared.segments.size) {
        IntArray(prepared.segments.size) { -1 }.also { arr ->
            focusEntries.forEachIndexed { slot, (segIdx, _) -> arr[segIdx] = slot }
        }
    }
    val focusGeometry = if (singleLine && wordFocusScroll) {
        remember(focusSpans.size) { WordFocusGeometry(focusSpans.size) }
    } else null
    val latestOnLayoutPlan = rememberUpdatedState(onLayoutPlan)
    val hdrTypeface = resolvedTypeface as? android.graphics.Typeface
    val layoutDirection = LocalLayoutDirection.current

    if (singleLine) {
        val singlePlan = remember(prepared, effectiveRenderStyle, lyricMeasurer, style.textAlign, layoutDirection) {
            LyricLayoutEngine.layoutVocal(
                prepared = prepared,
                maxWidthPx = 0f,
                style = effectiveRenderStyle,
                measurer = lyricMeasurer,
                singleLine = true,
                textAlign = style.textAlign,
                layoutDirection = layoutDirection
            )
        }
        val singleSweep = remember(prepared, singlePlan) {
            LyricLayoutEngine.buildSweepPlan(prepared, singlePlan)
        }
        SideEffect {
            focusGeometry?.let { geo ->
                val slotCount = geo.lefts.size
                val minLeft = FloatArray(slotCount) { Float.POSITIVE_INFINITY }
                val maxRight = FloatArray(slotCount) { Float.NEGATIVE_INFINITY }
                singlePlan.blocks.forEach { block ->
                    val slot = if (block.partIndex in focusSegmentToSlot.indices) {
                        focusSegmentToSlot[block.partIndex]
                    } else -1
                    if (slot in 0 until slotCount) {
                        minLeft[slot] = minOf(minLeft[slot], block.bounds.left)
                        maxRight[slot] = maxOf(maxRight[slot], block.bounds.right)
                    }
                }
                for (slot in 0 until slotCount) {
                    if (minLeft[slot].isFinite() && maxRight[slot].isFinite()) {
                        geo.set(slot, minLeft[slot], (maxRight[slot] - minLeft[slot]).coerceAtLeast(0f))
                    } else {
                        geo.set(slot, 0f, 0f)
                    }
                }
            }
            latestOnLayoutPlan.value?.invoke(singlePlan)
        }
        val canvasContent: @Composable () -> Unit = {
            VocalPlanCanvas(
                layoutPlan = singlePlan,
                sweepPlan = singleSweep,
                positionState = positionState,
                active = active,
                baseStyle = style,
                rubyStyle = rubyStyle,
                contentColor = contentColor,
                wordLiftEnabled = wordLiftEnabled,
                wordLiftScale = wordLiftScale,
                sustainGlowScale = sustainGlowScale,
                unsungAlpha = unsungDimAlpha,
                outlineColor = outlineColor,
                outlineWidth = outlineWidth,
                glowColor = glowColor,
                glowRadius = glowRadius,
                rainbowEnabled = rainbowEnabled,
                hdrHighlightEnabled = hdrHighlightEnabled,
                hdrTypeface = hdrTypeface,
                rubyBelow = rubyBelow,
                onCanvasPositioned = onCanvasPositioned,
                modifier = Modifier
            )
        }
        if (followWordFocus) {
            AppleMusicFocusedTimedRow(
                blocks = singlePlan.blocks,
                positionMs = positionState.value,
                active = active,
                horizontalArrangement = horizontalArrangement,
                rubyBelow = rubyBelow,
                modifier = modifier,
                content = canvasContent
            )
        } else if (wordFocusScroll) {
            WordFocusScrollViewport(
                positionMs = positionState,
                lineStartMs = prepared.timeMs,
                lineEndMs = prepared.endMs,
                spans = focusSpans,
                geometry = focusGeometry,
                modifier = modifier,
                content = canvasContent
            )
        } else if (lineProgressScroll) {
            LineProgressScrollViewport(
                positionMs = positionState,
                lineStartMs = prepared.timeMs,
                lineEndMs = prepared.endMs,
                textAlign = style.textAlign,
                modifier = modifier,
                content = canvasContent
            )
        } else {
            Row(
                modifier = modifier.then(if (statusBarMarquee) Modifier.basicMarquee() else Modifier),
                horizontalArrangement = horizontalArrangement,
                verticalAlignment = if (rubyBelow) Alignment.Top else Alignment.Bottom
            ) {
                canvasContent()
            }
        }
    } else {
        BoxWithConstraints(modifier = modifier) {
            val maxWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val multiPlan = remember(prepared, maxWidthPx, effectiveRenderStyle, lyricMeasurer, style.textAlign, layoutDirection) {
                LyricLayoutEngine.layoutVocal(
                    prepared = prepared,
                    maxWidthPx = maxWidthPx,
                    style = effectiveRenderStyle,
                    measurer = lyricMeasurer,
                    singleLine = false,
                    textAlign = style.textAlign,
                    layoutDirection = layoutDirection
                )
            }
            val multiSweep = remember(prepared, multiPlan) {
                LyricLayoutEngine.buildSweepPlan(prepared, multiPlan)
            }
            SideEffect {
                latestOnLayoutPlan.value?.invoke(multiPlan)
            }
            VocalPlanCanvas(
                layoutPlan = multiPlan,
                sweepPlan = multiSweep,
                positionState = positionState,
                active = active,
                baseStyle = style,
                rubyStyle = rubyStyle,
                contentColor = contentColor,
                wordLiftEnabled = wordLiftEnabled,
                wordLiftScale = wordLiftScale,
                sustainGlowScale = sustainGlowScale,
                unsungAlpha = unsungDimAlpha,
                outlineColor = outlineColor,
                outlineWidth = outlineWidth,
                glowColor = glowColor,
                glowRadius = glowRadius,
                rainbowEnabled = rainbowEnabled,
                hdrHighlightEnabled = hdrHighlightEnabled,
                hdrTypeface = hdrTypeface,
                rubyBelow = rubyBelow,
                onCanvasPositioned = onCanvasPositioned,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Single unified draw-phase renderer driven directly by [VocalLayoutPlan] and [VocalSweepPlan].
 * Draws body glyphs, explicit Ruby, and inline aligned transliteration in one pass with per-block
 * lift, long-note glow/Flamingo wave, feathering, stroke, rainbow/HDR highlight, and [WordHitTarget]
 * tap hit-testing—without creating per-word composable subtrees.
 */
@Composable
private fun VocalPlanCanvas(
    layoutPlan: VocalLayoutPlan,
    sweepPlan: VocalSweepPlan,
    positionState: State<Long>,
    active: Boolean,
    baseStyle: TextStyle,
    rubyStyle: TextStyle?,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    wordLiftScale: Float,
    sustainGlowScale: Float,
    unsungAlpha: Float,
    outlineColor: Color?,
    outlineWidth: Float,
    glowColor: Color?,
    glowRadius: Float,
    rainbowEnabled: Boolean,
    hdrHighlightEnabled: Boolean,
    hdrTypeface: android.graphics.Typeface?,
    rubyBelow: Boolean,
    onCanvasPositioned: ((androidx.compose.ui.layout.LayoutCoordinates) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val referenceMotion = LocalReferenceLyricMotion.current
    val sustainTailExtended = LocalLyricSustainTailExtended.current
    val baseAlpha = baseStyle.color.alpha
    val bright = contentColor.copy(alpha = baseAlpha)
    val dimFactor = unsungAlpha.coerceIn(0f, 1f)
    val dim = contentColor.copy(alpha = baseAlpha * dimFactor)
    val rubyBaseColor = rubyStyle?.color ?: contentColor.copy(alpha = baseAlpha * 0.74f)
    val rubyDimColor = rubyBaseColor.copy(alpha = rubyBaseColor.alpha * dimFactor)
    val useRainbow = rainbowEnabled && active
    val maskedGlow = if (glowColor != null && glowRadius > 0f) rememberGraphicsLayer() else null
    val effectiveSustainGlowScale = if (hdrHighlightEnabled) {
        (sustainGlowScale * LyricHdrBrightnessRatio).coerceAtMost(2.2f)
    } else {
        sustainGlowScale
    }
    val glowCap = if (hdrHighlightEnabled) 2.2f else 1.5f
    val hdrHalo = remember { HdrGlyphHalo() }

    val blockCount = layoutPlan.blocks.size
    val bodySegByBlock = remember(sweepPlan, blockCount) {
        Array<SweepSegment?>(blockCount) { null }.also { arr ->
            sweepPlan.body.segments.forEach { seg ->
                if (seg.blockIndex in 0 until blockCount) arr[seg.blockIndex] = seg
            }
        }
    }
    val rubySegsByBlock = remember(sweepPlan, blockCount) {
        Array<HashMap<Int, SweepSegment>>(blockCount) { HashMap() }.also { arr ->
            sweepPlan.ruby?.segments?.forEachIndexed { fallbackIdx, seg ->
                if (seg.blockIndex in 0 until blockCount) {
                    val key = if (seg.runIndex >= 0) seg.runIndex else fallbackIdx
                    arr[seg.blockIndex][key] = seg
                }
            }
        }
    }
    val pronSegsByBlock = remember(sweepPlan, blockCount) {
        Array<HashMap<Int, SweepSegment>>(blockCount) { HashMap() }.also { arr ->
            sweepPlan.pronunciation?.segments?.forEachIndexed { fallbackIdx, seg ->
                if (seg.blockIndex in 0 until blockCount) {
                    val key = if (seg.runIndex >= 0) seg.runIndex else fallbackIdx
                    arr[seg.blockIndex][key] = seg
                }
            }
        }
    }
    Layout(
        modifier = modifier
            .then(
                if (onCanvasPositioned != null) {
                    Modifier.onGloballyPositioned(onCanvasPositioned)
                } else {
                    Modifier
                }
            )
            .drawBehind {
                val clock = if (active) positionState.value else Long.MIN_VALUE
                val fontSizePx = baseStyle.fontSize.toPx().coerceAtLeast(1f)
                val rainbowAlpha = if (hdrHighlightEnabled) {
                    (baseAlpha * LyricHdrBrightnessRatio).coerceAtMost(1f)
                } else {
                    baseAlpha
                }
                val fillColor = if (useRainbow) {
                    karaokeRainbowColor(0.5f, baseAlpha).withHdrHighlightBoost(hdrHighlightEnabled)
                } else {
                    bright.withHdrHighlightBoost(hdrHighlightEnabled && active)
                }

                layoutPlan.blocks.forEachIndexed { blockIndex, block ->
                    val bodyLayout = block.layoutResult ?: return@forEachIndexed
                    val bodySeg = bodySegByBlock[blockIndex]
                    val startMs = block.startMs
                    val endMs = block.endMs
                    val isUntimedBlock = bodySeg == null
                    val progress = when {
                        isUntimedBlock -> 1f
                        !active || clock == Long.MIN_VALUE -> 0f
                        else -> bodySeg.fraction(clock)
                    }

                    val (sustainStartMs, sustainEndMs) = if (
                        block.rubyRuns.count { it.sustainEligible } > 1 &&
                        clock != Long.MIN_VALUE
                    ) {
                        val activeRuby = block.rubyRuns.firstOrNull { run ->
                            run.sustainEligible &&
                                run.startMs != null &&
                                run.endMs != null &&
                                clock in run.startMs until run.endMs
                        } ?: block.rubyRuns.lastOrNull { run ->
                            run.sustainEligible &&
                                run.startMs != null &&
                                run.endMs != null &&
                                run.startMs <= clock
                        }
                        if (activeRuby != null) {
                            activeRuby.startMs to activeRuby.endMs
                        } else {
                            block.sustainStartMs to block.sustainEndMs
                        }
                    } else {
                        block.sustainStartMs to block.sustainEndMs
                    }
                    val sustainDurationMs = if (sustainStartMs != null && sustainEndMs != null) {
                        (sustainEndMs - sustainStartMs).coerceAtLeast(0L)
                    } else 0L
                    val letterCount = bodyLayout.layoutInput.text.length
                    val waveEligible = referenceMotion && sustainStartMs != null && sustainEndMs != null &&
                        sustainDurationMs >= 1000L && letterCount in 2..10
                    val waveActive = active && clock != Long.MIN_VALUE && waveEligible &&
                        clock > sustainStartMs && clock < sustainEndMs

                    val liftY = if (isUntimedBlock) {
                        0f
                    } else if (referenceMotion && wordLiftEnabled && active && clock != Long.MIN_VALUE && startMs != null) {
                        -2.dp.toPx() * appleReferenceWordLift((clock - startMs).coerceAtLeast(0L)) * wordLiftScale.coerceIn(0f, 1f)
                    } else {
                        -appleMusicKaraokeLiftPx(
                            wordLiftEnabled = wordLiftEnabled,
                            textSizePx = fontSizePx,
                            progress = progress,
                            wordLiftScale = wordLiftScale
                        )
                    }

                    var blockScale = 1f
                    if (referenceMotion && sustainStartMs != null && sustainEndMs != null && active && clock != Long.MIN_VALUE && !waveEligible) {
                        val amount = ((sustainDurationMs / 1000f).coerceIn(1f, 2f) - 1f) * 0.03f
                        val emphasis = appleReferenceEmphasis(clock - sustainStartMs, sustainDurationMs, sustainTailExtended)
                        blockScale = 1f + amount * emphasis * sustainGlowScale.coerceIn(0f, 1f)
                    }
                    val blockWidth = block.bounds.width.coerceAtLeast(1f)
                    val leftRoom = block.bounds.left.coerceAtLeast(0f)
                    val rightRoom = (layoutPlan.totalWidthPx - block.bounds.right).coerceAtLeast(0f)
                    if (blockWidth > 0f) {
                        blockScale = blockScale.coerceAtMost(1f + (leftRoom + rightRoom) / blockWidth)
                    }
                    val overflow = blockWidth * (blockScale - 1f) / 2f
                    val nudgeX = (overflow - leftRoom).coerceAtLeast(0f) - (overflow - rightRoom).coerceAtLeast(0f)
                    val pivotX = (block.bounds.left + block.bounds.right) / 2f
                    val pivotY = if (rubyBelow) block.bounds.top else block.bounds.bottom
                    val rowWidth = layoutPlan.rows.getOrNull(block.rowIndex)?.widthPx ?: layoutPlan.totalWidthPx

                    val drawSingleBlockBody: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                        val wordWidth = bodyLayout.size.width.toFloat().coerceAtLeast(1f)
                        val wordHeight = bodyLayout.size.height.toFloat().coerceAtLeast(1f)
                        val isRtl = block.isRtl

                        if (outlineColor != null && outlineWidth > 0f) {
                            drawText(
                                textLayoutResult = bodyLayout,
                                color = outlineColor,
                                drawStyle = Stroke(width = outlineWidth)
                            )
                        }

                        val envelope = if (sustainStartMs != null && sustainEndMs != null && active && clock != Long.MIN_VALUE) {
                            computeSustainEnvelope(
                                clock = clock,
                                sustainStartMs = sustainStartMs,
                                sustainEndMs = sustainEndMs,
                                sustainDurationMs = sustainDurationMs,
                                referenceMotion = referenceMotion,
                                sustainTailExtended = sustainTailExtended
                            )
                        } else 0f
                        val glow = envelope.coerceIn(0f, 1f) * effectiveSustainGlowScale.coerceIn(0f, glowCap)
                        val feather = if (referenceMotion) {
                            (30.dp.toPx() / wordWidth).coerceIn(0.15f, 1f)
                        } else DefaultKaraokeFeather
                        val revealStops = karaokeHaloMaskStops(progress, isRtl, feather)

                        if (maskedGlow != null && glowColor != null && progress > 0f && !isUntimedBlock) {
                            val padding = kotlin.math.ceil(glowRadius * 3f).toInt()
                            maskedGlow.compositingStrategy = CompositingStrategy.Offscreen
                            maskedGlow.renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31) {
                                BlurEffect(glowRadius, glowRadius, TileMode.Decal)
                            } else null
                            maskedGlow.record(size = IntSize(bodyLayout.size.width + padding * 2, bodyLayout.size.height * 3)) {
                                drawText(
                                    textLayoutResult = bodyLayout,
                                    color = glowColor.copy(alpha = glowColor.alpha * baseAlpha),
                                    topLeft = Offset(padding.toFloat(), wordHeight)
                                )
                                drawRect(
                                    Brush.horizontalGradient(
                                        colorStops = revealStops.map { (x, c) -> x to c.copy(alpha = c.alpha * c.alpha) }.toTypedArray(),
                                        startX = padding.toFloat(),
                                        endX = padding + wordWidth
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            }
                            withTransform({ translate(-padding.toFloat(), -wordHeight) }) { drawLayer(maskedGlow) }
                        }

                        if (glow > 0f && progress > 0f && !isUntimedBlock) {
                            val haloBounds = androidx.compose.ui.geometry.Rect(
                                -24.dp.toPx(), -wordHeight,
                                wordWidth + 24.dp.toPx(), wordHeight * 2f
                            )
                            val haloCanvas = drawContext.canvas
                            haloCanvas.saveLayer(haloBounds, androidx.compose.ui.graphics.Paint())
                            try {
                                val durationScale = ((sustainDurationMs - 600L).coerceAtLeast(0L) / 2_400f).coerceIn(0f, 1f)
                                val hdrGain = if (hdrHighlightEnabled && active) LyricHdrWindow.gain.floatValue else 1f
                                if (hdrGain > 1.01f) {
                                    hdrHalo.draw(
                                        scope = this,
                                        layout = bodyLayout,
                                        typeface = hdrTypeface,
                                        fontSizePx = fontSizePx,
                                        letterSpacingEm = if (baseStyle.letterSpacing.isEm) baseStyle.letterSpacing.value
                                        else if (baseStyle.letterSpacing.isSp && baseStyle.fontSize.isSp && baseStyle.fontSize.value > 0f)
                                            baseStyle.letterSpacing.value / baseStyle.fontSize.value
                                        else 0f,
                                        color = contentColor,
                                        alpha = ((0.32f + durationScale * 0.14f) * glow * baseAlpha).coerceIn(0f, 1f),
                                        blurRadius = (8f + durationScale * 6f) * glow,
                                        gain = hdrGain
                                    )
                                } else {
                                    val haloColor = contentColor.withHdrHighlightBoost(hdrHighlightEnabled && active)
                                    drawText(
                                        textLayoutResult = bodyLayout,
                                        color = haloColor.copy(
                                            alpha = ((0.05f + durationScale * 0.08f) * glow * baseAlpha).coerceIn(0f, 1f)
                                        ),
                                        shadow = Shadow(
                                            color = haloColor.copy(
                                                alpha = ((0.32f + durationScale * 0.14f) * glow * baseAlpha).coerceIn(0f, 1f)
                                            ),
                                            offset = Offset.Zero,
                                            blurRadius = (8f + durationScale * 6f) * glow
                                        )
                                    )
                                }
                                if (progress < 1f) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colorStops = revealStops,
                                            startX = 0f,
                                            endX = wordWidth
                                        ),
                                        topLeft = haloBounds.topLeft,
                                        size = haloBounds.size,
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            } finally {
                                haloCanvas.restore()
                            }
                        }

                        val glowShadow = glow.takeIf { it > 0.05f }?.let { glowAlpha ->
                            val shadowBase = contentColor.withHdrHighlightBoost(hdrHighlightEnabled && active)
                            Shadow(
                                color = shadowBase.copy(alpha = 0.24f * baseAlpha * glowAlpha),
                                offset = Offset.Zero,
                                blurRadius = 6f * glowAlpha
                            )
                        }

                        // The gradient stops already carry opacity. Both brush draws must reset
                        // the cached TextPaint alpha left by the halo or the dim base.
                        val lineRainbow = useRainbow && rowWidth > wordWidth + 0.5f
                        val lineOffsetX = if (lineRainbow) block.bounds.left else 0f

                        when {
                            isUntimedBlock -> drawText(textLayoutResult = bodyLayout, color = bright)
                            progress <= 0f -> drawText(textLayoutResult = bodyLayout, color = dim)
                            progress >= 1f -> {
                                if (useRainbow) {
                                    drawText(
                                        textLayoutResult = bodyLayout,
                                        brush = if (lineRainbow) {
                                            karaokeRainbowLineBrush(rainbowAlpha, rowWidth, lineOffsetX, isRtl)
                                        } else {
                                            karaokeRainbowBrush(rainbowAlpha, wordWidth, isRtl)
                                        },
                                        alpha = 1f,
                                        shadow = glowShadow
                                    )
                                } else {
                                    drawText(textLayoutResult = bodyLayout, color = fillColor, shadow = glowShadow)
                                }
                            }
                            else -> {
                                drawText(textLayoutResult = bodyLayout, color = dim)
                                val fillCanvas = drawContext.canvas
                                fillCanvas.saveLayer(
                                    androidx.compose.ui.geometry.Rect(0f, -wordHeight, wordWidth, wordHeight * 2f),
                                    androidx.compose.ui.graphics.Paint()
                                )
                                try {
                                    if (useRainbow) {
                                        drawText(
                                            textLayoutResult = bodyLayout,
                                            brush = if (lineRainbow) {
                                                karaokeRainbowLineBrush(rainbowAlpha, rowWidth, lineOffsetX, isRtl)
                                            } else {
                                                karaokeRainbowBrush(rainbowAlpha, wordWidth, isRtl)
                                            },
                                            alpha = 1f
                                        )
                                    } else {
                                        drawText(textLayoutResult = bodyLayout, color = fillColor)
                                    }
                                    drawRect(
                                        brush = Brush.horizontalGradient(colorStops = revealStops, startX = 0f, endX = wordWidth),
                                        topLeft = Offset(0f, -wordHeight),
                                        size = androidx.compose.ui.geometry.Size(wordWidth, wordHeight * 3f),
                                        blendMode = BlendMode.DstIn
                                    )
                                } finally {
                                    fillCanvas.restore()
                                }
                            }
                        }
                    }

                    withTransform({
                        translate(left = nudgeX, top = liftY)
                        if (blockScale != 1f) {
                            scale(blockScale, blockScale, pivot = Offset(pivotX, pivotY))
                        }
                    }) {
                        // Draw primary word glyphs translated to block.bounds.topLeft
                        withTransform({ translate(left = block.bounds.left, top = block.bounds.top) }) {
                            val wordHeight = bodyLayout.size.height.toFloat().coerceAtLeast(1f)
                            val wordWidth = bodyLayout.size.width.toFloat().coerceAtLeast(1f)
                            if (waveActive) {
                                val elapsed = clock - sustainStartMs
                                val strength = flamingoWaveStrength(sustainDurationMs) * sustainGlowScale.coerceIn(0f, 1f)
                                val waveLiftPx = 1.dp.toPx()
                                for (idx in 0 until letterCount) {
                                    val box = bodyLayout.getBoundingBox(idx)
                                    val left = if (idx == 0) 0f else box.left
                                    val right = if (idx == letterCount - 1) wordWidth else box.right
                                    if (right <= left) continue
                                    val bell = flamingoLetterEmphasis(elapsed, sustainDurationMs, idx, letterCount)
                                    val letterScale = 1f + (0.06f + 0.06f * strength) * bell * strength.coerceAtLeast(0.35f)
                                    clipRect(left = left, top = -wordHeight, right = right, bottom = wordHeight * 2f) {
                                        withTransform({
                                            translate(top = -waveLiftPx * bell * strength)
                                            scale(letterScale, letterScale, pivot = Offset((box.left + box.right) / 2f, box.bottom))
                                        }) {
                                            drawSingleBlockBody()
                                        }
                                    }
                                }
                            } else if (glowColor != null && glowRadius > 0f) {
                                // Keep completed word's golden bloom confined to its own horizontal bounds.
                                clipRect(left = 0f, top = -wordHeight, right = wordWidth, bottom = wordHeight * 2f) {
                                    drawSingleBlockBody()
                                }
                            } else {
                                drawSingleBlockBody()
                            }
                        }

                        // Draw explicit Ruby runs & inline pronunciation runs (lifting together with owning word)
                        val rubyRainbowAlpha = if (hdrHighlightEnabled) {
                            (rubyBaseColor.alpha * LyricHdrBrightnessRatio).coerceAtMost(1f)
                        } else {
                            rubyBaseColor.alpha
                        }
                        fun drawAnnotationRuns(
                            runs: List<PlacedAnnotationRun>,
                            segsByRun: Map<Int, SweepSegment>,
                            rowWidth: Float
                        ) {
                            runs.forEachIndexed { runIdx, run ->
                                val runLayout = run.layoutResult ?: return@forEachIndexed
                                val seg = segsByRun[runIdx]
                                val frac = when {
                                    seg == null -> 1f
                                    !active || clock == Long.MIN_VALUE -> 0f
                                    else -> seg.fraction(clock)
                                }
                                val runStartMs = run.startMs
                                val runEndMs = run.endMs
                                val runEnvelope = if (
                                    run.sustainEligible &&
                                    active &&
                                    clock != Long.MIN_VALUE &&
                                    runStartMs != null &&
                                    runEndMs != null
                                ) {
                                    computeSustainEnvelope(
                                        clock = clock,
                                        sustainStartMs = runStartMs,
                                        sustainEndMs = runEndMs,
                                        sustainDurationMs = (runEndMs - runStartMs).coerceAtLeast(0L),
                                        referenceMotion = referenceMotion,
                                        sustainTailExtended = sustainTailExtended
                                    )
                                } else 0f
                                val runGlow = runEnvelope.coerceIn(0f, 1f) * effectiveSustainGlowScale.coerceIn(0f, glowCap)
                                val rubyGlowShadow = if (runGlow > 0.05f && frac > 0f) {
                                    val shadowBase = contentColor.withHdrHighlightBoost(hdrHighlightEnabled && active)
                                    Shadow(
                                        color = shadowBase.copy(alpha = (0.24f * rubyBaseColor.alpha * runGlow).coerceIn(0f, 1f)),
                                        offset = Offset.Zero,
                                        blurRadius = 6f * runGlow
                                    )
                                } else null

                                withTransform({ translate(left = run.bounds.left, top = run.bounds.top) }) {
                                    val rw = runLayout.size.width.toFloat()
                                    val rh = runLayout.size.height.toFloat()
                                    when {
                                        frac <= 0f -> drawText(textLayoutResult = runLayout, color = rubyDimColor)
                                        frac >= 1f -> drawAnnotationRunSung(
                                            runLayout = runLayout,
                                            run = run,
                                            useRainbow = useRainbow,
                                            rubyBaseColor = rubyBaseColor,
                                            rubyRainbowAlpha = rubyRainbowAlpha,
                                            rowWidth = rowWidth,
                                            rubyGlowShadow = rubyGlowShadow
                                        )
                                        else -> {
                                            drawText(textLayoutResult = runLayout, color = rubyDimColor)
                                            val edge = if (run.isRtl) rw * (1f - frac) else rw * frac
                                            clipRect(
                                                left = if (run.isRtl) edge else 0f,
                                                top = if (rubyGlowShadow != null) -rh else 0f,
                                                right = if (run.isRtl) rw else edge,
                                                bottom = if (rubyGlowShadow != null) rh * 2f else rh
                                            ) {
                                                drawAnnotationRunSung(
                                                    runLayout = runLayout,
                                                    run = run,
                                                    useRainbow = useRainbow,
                                                    rubyBaseColor = rubyBaseColor,
                                                    rubyRainbowAlpha = rubyRainbowAlpha,
                                                    rowWidth = rowWidth,
                                                    rubyGlowShadow = rubyGlowShadow
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (block.rubyRuns.isNotEmpty()) {
                            drawAnnotationRuns(block.rubyRuns, rubySegsByBlock[blockIndex], rowWidth)
                        }
                        if (block.inlinePronunciationRuns.isNotEmpty()) {
                            drawAnnotationRuns(block.inlinePronunciationRuns, pronSegsByBlock[blockIndex], rowWidth)
                        }
                    }
                }
            },
        content = {}
    ) { _, constraints ->
        val w = layoutPlan.totalWidthPx.roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = layoutPlan.totalHeightPx.roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(w, h) {}
    }
}

private fun computeSustainEnvelope(
    clock: Long,
    sustainStartMs: Long,
    sustainEndMs: Long,
    sustainDurationMs: Long,
    referenceMotion: Boolean,
    sustainTailExtended: Boolean
): Float = when {
    referenceMotion -> appleReferenceEmphasis(clock - sustainStartMs, sustainDurationMs, sustainTailExtended)
    clock in sustainStartMs until sustainEndMs -> {
        val p = ((clock - sustainStartMs).toFloat() / sustainDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (p < 0.7f) sin((p / 0.7f) * (PI.toFloat() / 2f))
        else cos(((p - 0.7f) / 0.3f) * (PI.toFloat() / 2f))
    }
    else -> 0f
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAnnotationRunSung(
    runLayout: TextLayoutResult,
    run: PlacedAnnotationRun,
    useRainbow: Boolean,
    rubyBaseColor: Color,
    rubyRainbowAlpha: Float,
    rowWidth: Float,
    rubyGlowShadow: Shadow?
) {
    if (useRainbow) {
        val rw = runLayout.size.width.toFloat()
        drawText(
            textLayoutResult = runLayout,
            brush = if (rowWidth > rw + 0.5f) {
                karaokeRainbowLineBrush(rubyRainbowAlpha, rowWidth, run.bounds.left, run.isRtl)
            } else {
                karaokeRainbowBrush(rubyRainbowAlpha, rw, run.isRtl)
            },
            alpha = 1f,
            shadow = rubyGlowShadow
        )
    } else {
        drawText(
            textLayoutResult = runLayout,
            color = rubyBaseColor,
            shadow = rubyGlowShadow
        )
    }
}

@Composable
private fun AppleMusicFocusedTimedRow(
    blocks: List<PlacedWordBlock>,
    positionMs: Long,
    active: Boolean,
    horizontalArrangement: Arrangement.Horizontal,
    rubyBelow: Boolean = false,
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        var contentWidthPx by remember(blocks) { mutableIntStateOf(0) }
        val focusIndex = if (!active || blocks.isEmpty()) {
            0
        } else {
            blocks.indexOfLast { (it.startMs ?: Long.MAX_VALUE) <= positionMs }
                .coerceIn(0, blocks.lastIndex)
        }
        val focusFraction = if (blocks.size <= 1) {
            0f
        } else {
            focusIndex.toFloat() / (blocks.lastIndex).coerceAtLeast(1)
        }
        val targetOffset = ((contentWidthPx - viewportWidthPx).coerceAtLeast(0f) * focusFraction)
        val animatedOffset = remember { Animatable(0f) }
        LaunchedEffect(targetOffset) {
            animatedOffset.animateTo(
                targetValue = targetOffset,
                animationSpec = tween(durationMillis = 90)
            )
        }
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Row(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .wrapContentWidth(unbounded = true)
                .onSizeChanged { contentWidthPx = it.width }
                .graphicsLayer { translationX = if (isRtl) animatedOffset.value else -animatedOffset.value },
            horizontalArrangement = horizontalArrangement,
            verticalAlignment = if (rubyBelow) Alignment.Top else Alignment.Bottom
        ) {
            content()
        }
    }
}

/**
 * Per-unit geometry for [WordFocusScrollViewport] (#815 ⑥-②). Each karaoke unit writes its
 * position once from `onGloballyPositioned` — layout phase only, never on the frame clock. The
 * arrays are plain and mutated in place, so the scrolling layer always reads the current layout
 * without any snapshot subscription or recomposition.
 */
internal class WordFocusGeometry(size: Int) {
    val lefts = FloatArray(size)
    val widths = FloatArray(size)

    fun set(index: Int, leftPx: Float, widthPx: Float) {
        if (index !in lefts.indices) return
        lefts[index] = leftPx
        widths[index] = widthPx
    }
}

/**
 * Word-synced horizontal scroll for a single-line lyric wider than its viewport (#815 ⑥-②).
 * Holds the start of the line until the sung word reaches the hold anchor, follows the sung
 * word, and stops once the line's right end is inside the viewport. The target is computed from
 * the frame clock every frame in the layer phase; a short spring smooths retargets so nothing
 * jumps (a seek, a new line, a layout change).
 */
@Composable
private fun WordFocusScrollViewport(
    positionMs: State<Long>,
    lineStartMs: Long,
    lineEndMs: Long,
    spans: List<WordFocusSpan>,
    geometry: WordFocusGeometry? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        var contentWidthPx by remember(lineStartMs, lineEndMs) { mutableIntStateOf(0) }
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // The geometry arrays are live references mutated by the units' layout pass, so this
        // spec only needs rebuilding when the spans, line or viewport change.
        val spec = remember(spans, lineStartMs, lineEndMs, viewportWidthPx, contentWidthPx, isRtl) {
            LyricWordFocusScrollSpec(
                viewportWidthPx = viewportWidthPx,
                contentWidthPx = contentWidthPx.toFloat(),
                wordLeftsPx = geometry?.lefts ?: FloatArray(0),
                wordWidthsPx = geometry?.widths ?: FloatArray(0),
                spans = spans,
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
                isRtl = isRtl
            )
        }
        // Smooth follower: tracks the per-frame target with a short critically-damped lag so
        // seeks and line changes glide instead of snapping. Spring state lives outside the
        // layer so it survives recomposition.
        val follower = remember(lineStartMs) { WordFocusScrollFollower() }
        // A new line begins at rest at its start; never glide in from the previous line's offset.
        LaunchedEffect(lineStartMs) { follower.reset(0f) }
        Box(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .wrapContentWidth(unbounded = true)
                    .onSizeChanged { contentWidthPx = it.width }
                    .graphicsLayer {
                        if (!viewportWidthPx.isFinite() || viewportWidthPx <= 0f || contentWidthPx <= 0) {
                            translationX = 0f
                            return@graphicsLayer
                        }
                        // Geometry may be incomplete for one frame after a line change; the rule
                        // then falls back to the duration sweep, which is still monotonic.
                        val target = LyricWordFocusScroll.targetOffsetPx(spec, positionMs.value)
                        val offset = follower.step(target)
                        translationX = if (isRtl) offset else -offset
                    }
            ) {
                content()
            }
        }
    }
}

/** Frame-rate independent exponential approach toward a target; no allocation per frame. */
private class WordFocusScrollFollower {
    private var current = 0f
    private var lastFrameNs = 0L

    fun reset(value: Float) {
        current = value
        lastFrameNs = 0L
    }

    fun step(target: Float): Float {
        val nowNs = System.nanoTime()
        if (lastFrameNs == 0L) {
            lastFrameNs = nowNs
            // A new line starts at rest at its beginning; a line change must not glide from
            // the previous line's offset. Snap when the target went backwards (seek/new line).
            if (target < current) current = target
            return current
        }
        val dtSeconds = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
        lastFrameNs = nowNs
        if (target < current) {
            // Backwards targets (seek) land immediately; forward motion is what gets smoothed.
            current = target
            return current
        }
        // Time constant ~110 ms: enough to hide word-boundary steps, tight enough to track.
        val alpha = 1f - kotlin.math.exp(-dtSeconds / 0.11f)
        current += (target - current) * alpha
        if (kotlin.math.abs(target - current) < 0.25f) current = target
        return current
    }
}

/**
 * Duration-synced horizontal scroll for a single-line lyric that overflows its viewport (#727).
 * Unlike basicMarquee the offset is deterministic: the leading edge of the line is visible when
 * the line starts and the trailing edge has scrolled fully into view by the line's timed end.
 * Lines that fit keep their text alignment; the position clock is read in the layer phase so the
 * scroll advances every frame without recomposing the words.
 */
@Composable
private fun LineProgressScrollViewport(
    positionMs: State<Long>,
    lineStartMs: Long,
    lineEndMs: Long,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        var contentWidthPx by remember(lineStartMs, lineEndMs) { mutableIntStateOf(0) }
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .wrapContentWidth(unbounded = true)
                    .onSizeChanged { contentWidthPx = it.width }
                    .graphicsLayer {
                        if (!viewportWidthPx.isFinite() || viewportWidthPx <= 0f || contentWidthPx <= 0) {
                            // No bounded viewport to scroll inside; draw from the start.
                            translationX = 0f
                            return@graphicsLayer
                        }
                        val overflow = (contentWidthPx - viewportWidthPx).coerceAtLeast(0f)
                        val span = (lineEndMs - lineStartMs).coerceAtLeast(1L)
                        val progress =
                            ((positionMs.value - lineStartMs).toFloat() / span).coerceIn(0f, 1f)
                        val alignmentOffset = if (overflow <= 0f) {
                            when (textAlign) {
                                TextAlign.Center -> (viewportWidthPx - contentWidthPx) / 2f
                                TextAlign.End -> if (isRtl) 0f else viewportWidthPx - contentWidthPx
                                else -> if (isRtl) viewportWidthPx - contentWidthPx else 0f
                            }
                        } else {
                            0f
                        }
                        translationX = alignmentOffset + if (isRtl) {
                            -overflow * (1f - progress)
                        } else {
                            -overflow * progress
                        }
                    }
            ) {
                content()
            }
        }
    }
}

/** A single untimed lyric row measured at its natural width inside a scrolling viewport. */
@Composable
private fun UntimedScrollableText(
    text: String,
    style: TextStyle,
    outlineColor: Color?,
    outlineWidth: Float,
    glowColor: Color?,
    glowRadius: Float
) {
    val textGlow = if (glowColor != null && glowRadius > 0f) {
        Shadow(
            color = glowColor.copy(alpha = glowColor.alpha * style.color.alpha),
            offset = Offset.Zero,
            blurRadius = glowRadius
        )
    } else null
    if (outlineColor != null && outlineWidth > 0f) {
        Box {
            BasicText(
                text = text,
                style = style.copy(
                    color = outlineColor,
                    drawStyle = Stroke(width = outlineWidth),
                    shadow = null
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
            BasicText(
                text = text,
                style = style.copy(shadow = textGlow),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip
            )
        }
    } else {
        BasicText(
            text = text,
            style = style.copy(shadow = textGlow),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip
        )
    }
}


internal fun TextLayoutResult.visibleTextCenterX(): Float {
    var left = Float.POSITIVE_INFINITY
    var right = Float.NEGATIVE_INFINITY
    val text = layoutInput.text.text
    val start = text.indexOfFirst { !it.isWhitespace() && !it.isLyricPunctuation() }
    val end = text.indexOfLast { !it.isWhitespace() && !it.isLyricPunctuation() }
    if (start < 0) return size.width / 2f
    for (index in start..end) {
        val character = text[index]
        if (!character.isWhitespace()) {
            val bounds = getBoundingBox(index)
            left = minOf(left, bounds.left)
            right = maxOf(right, bounds.right)
        }
    }
    return if (left.isFinite() && right.isFinite()) (left + right) / 2f else size.width / 2f
}

private fun Char.isLyricPunctuation(): Boolean = when (Character.getType(this)) {
    Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(),
    Character.START_PUNCTUATION.toInt(), Character.END_PUNCTUATION.toInt(),
    Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
    Character.OTHER_PUNCTUATION.toInt() -> true
    else -> false
}


internal const val DefaultKaraokeDimAlphaFactor = 0.36f
internal const val DefaultKaraokeFeather = 0.15f

/** Feather behind the sung edge; even a wide halo must not reveal unsung letter contours. */
internal fun karaokeHaloMaskStops(progress: Float, isRtl: Boolean, feather: Float): Array<Pair<Float, Color>> = when {
    progress <= 0f -> arrayOf(0f to Color.Transparent, 1f to Color.Transparent)
    progress >= 1f -> arrayOf(0f to Color.White, 1f to Color.White)
    else -> karaokeFillStops(progress, Color.White, isRtl, feather)
}

/**
 * Classic 七彩 / ROYGBIV spectrum anchors (赤橙黄绿青蓝紫).
 * Used as brush colorStops; [karaokeRainbowColor] samples a continuous HSV sweep.
 */
internal val LyricSpectrumRainbowColors: List<Color> = listOf(
    Color(0xFFFF3B30), // 赤 red
    Color(0xFFFF9500), // 橙 orange
    Color(0xFFFFCC00), // 黄 yellow
    Color(0xFF34C759), // 绿 green
    Color(0xFF5AC8FA), // 青 cyan
    Color(0xFF007AFF), // 蓝 blue
    Color(0xFFAF52DE)  // 紫 violet
)

/** Lyricon-style HDR highlight brightness ratio (BasicStyle hdrBrightnessRatio default). */
internal val LyricHdrBrightnessRatio: Float get() = LyricHdrWindow.userRatio.floatValue

/**
 * Sample a continuous 七彩 spectrum at position t in 0..1.
 * HSV hue sweeps 0°→300° (red→violet) so karaoke fill looks like a real rainbow.
 */
internal fun karaokeRainbowColor(position: Float, alpha: Float): Color {
    val t = position.coerceIn(0f, 1f)
    return Color.hsv(
        hue = t * 300f,
        saturation = 0.88f,
        value = 1f,
        alpha = alpha.coerceIn(0f, 1f)
    )
}

/**
 * Static soft multi-stop horizontal 七彩 rainbow across [wordWidth].
 * Seven HSV-sampled stops (ROYGBIV) for a continuous spectrum brush.
 */
internal fun karaokeRainbowBrush(
    alpha: Float,
    wordWidth: Float,
    isRtl: Boolean
): Brush {
    val stopCount = LyricSpectrumRainbowColors.size.coerceAtLeast(2)
    val stops = Array(stopCount) { i ->
        val p = i / (stopCount - 1).toFloat()
        val sample = if (isRtl) 1f - p else p
        p to karaokeRainbowColor(sample, alpha)
    }
    return Brush.horizontalGradient(colorStops = stops, startX = 0f, endX = wordWidth.coerceAtLeast(1f))
}

/**
 * 整句七彩: the same seven-stop spectrum stretched across the whole lyric line, then shifted into a
 * single unit's drawing space. [lineOffsetX] is that unit's left edge inside the line, so the first
 * unit paints the start of the sweep and every later unit continues the spectrum exactly where the
 * previous one stopped instead of restarting ROYGBIV on each character.
 */
internal fun karaokeRainbowLineBrush(
    alpha: Float,
    lineWidth: Float,
    lineOffsetX: Float,
    isRtl: Boolean
): Brush {
    val span = lineWidth.coerceAtLeast(1f)
    val stopCount = LyricSpectrumRainbowColors.size.coerceAtLeast(2)
    val stops = Array(stopCount) { i ->
        val p = i / (stopCount - 1).toFloat()
        val sample = if (isRtl) 1f - p else p
        p to karaokeRainbowColor(sample, alpha)
    }
    return Brush.horizontalGradient(
        colorStops = stops,
        startX = -lineOffsetX,
        endX = span - lineOffsetX
    )
}

/**
 * SDR stand-in for Lyricon HDR highlight boost (~1.5× luminance).
 * Compose text does not practically wire DesiredHdrHeadroom; we brighten toward white.
 */
internal fun Color.withHdrHighlightBoost(enabled: Boolean, ratio: Float = LyricHdrBrightnessRatio): Color {
    if (!enabled || ratio <= 1f) return this
    val t = (1f - 1f / ratio).coerceIn(0f, 1f)
    return Color(
        red = (red + (1f - red) * t).coerceIn(0f, 1f),
        green = (green + (1f - green) * t).coerceIn(0f, 1f),
        blue = (blue + (1f - blue) * t).coerceIn(0f, 1f),
        alpha = alpha
    )
}

/**
 * Karaoke fill color stops.
 * Default / experimental trail: the soft edge traverses and clears the glyph by the timed end.
 * [qzCentered]: legacy soft zone centered on progress (half ahead / half behind) with
 * expanded domain so the edge fully clears at 0 and 1 — unused by the trail toggle.
 */
internal fun karaokeFillStops(
    progress: Float,
    bright: Color,
    isRtl: Boolean,
    feather: Float = DefaultKaraokeFeather,
    qzCentered: Boolean = false
): Array<Pair<Float, Color>> {
    val soft = feather.coerceIn(0.05f, 0.85f)
    if (!qzCentered) {
        // Let the feather leave the glyph by the timed word's end, as in 1.2.9. Clamping
        // the edge to progress left the final glyph pixels dim until the 100% branch,
        // which made every short CJK unit flash when the next word began.
        val edge = progress.coerceIn(0f, 1f) * (1f + soft)
        val solid = (edge - soft).coerceIn(0f, 1f)
        val clear = edge.coerceIn(0f, 1f)
        fun colorAt(x: Float): Color = bright.copy(
            alpha = bright.alpha * ((edge - x) / soft).coerceIn(0f, 1f)
        )
        val stops = sortedSetOf(0f, solid, clear, 1f).map { it to colorAt(it) }
        return if (isRtl) stops.asReversed().map { (x, color) -> 1f - x to color }.toTypedArray()
            else stops.toTypedArray()
    }
    val half = soft * 0.5f
    val center = ((1f + soft) * progress.coerceIn(0f, 1f)) - half
    val solidEnd = center - half
    val dimStart = center + half
    return if (isRtl) {
        val a = (1f - dimStart).coerceIn(0f, 1f)
        val b = (1f - solidEnd).coerceIn(a, 1f)
        arrayOf(
            0f to Color.Transparent,
            a to Color.Transparent,
            b to bright,
            1f to bright
        )
    } else {
        val a = solidEnd.coerceIn(0f, 1f)
        val b = dimStart.coerceIn(a, 1f)
        arrayOf(
            0f to bright,
            a to bright,
            b to Color.Transparent,
            1f to Color.Transparent
        )
    }
}

/**
 * Apple word-timed lyrics split English into sung syllables (`heart` / `brea` / `ker`).
 * Those pieces must wrap as one word. A break is allowed only at whitespace or where a
 * Latin word starts, so CJK can still wrap per character.
 */
internal fun lyricUnitBreakAllowedBefore(texts: List<String>): BooleanArray =
    BooleanArray(texts.size) { index ->
        index == 0 || (texts[index].isNotBlank() && (!continuesLatinWord(texts[index - 1], texts[index])) &&
            (texts[index].firstOrNull() ?: ' ' ) !in "，。！？、；：,.!?;:)]}）】」』" &&
            (texts[index - 1].lastOrNull() ?: ' ' ) !in "([{（【「『")
    }

private fun continuesLatinWord(previous: String, current: String): Boolean {
    if (previous.isEmpty() || current.isEmpty()) return false
    if (previous.last().isWhitespace() || current.first().isWhitespace()) return false
    val prevChar = previous.last()
    val nextChar = current.first()
    val prevJoins = prevChar.isAppleMusicLatinLetter() || prevChar == '\'' || prevChar == '’' || prevChar == '-'
    val nextJoins = nextChar.isAppleMusicLatinLetter() || nextChar == '\'' || nextChar == '’' || nextChar == '-'
    return prevJoins && nextJoins &&
        (prevChar.isAppleMusicLatinLetter() || nextChar.isAppleMusicLatinLetter())
}

/**
 * @return inclusive index ranges, one per visual row.
 * A Latin syllable run moves to the next row together when it fits there. A run wider than
 * the row still breaks, so one enormous word cannot overflow the screen.
 */
internal fun wrapLyricUnitRows(
    widths: IntArray,
    breakBefore: BooleanArray,
    availableWidth: Int
): List<IntRange> {
    return balancedLyricRows(widths, breakBefore, availableWidth)
}

private fun Char.isAppleMusicLatinLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

/**
 * Extended-range sustain halo. Draws the word's real glyphs (same typeface, size and line layout
 * as the Compose text) with a blur mask and a colour above SDR white. Compose text shadows are
 * clamped to 8-bit sRGB, and TextLayoutResult.getPathForRange returns selection boxes, not glyphs.
 */
internal class HdrGlyphHalo {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var blurKey = -1

    fun draw(
        scope: androidx.compose.ui.graphics.drawscope.DrawScope,
        layout: androidx.compose.ui.text.TextLayoutResult,
        typeface: android.graphics.Typeface?,
        fontSizePx: Float,
        letterSpacingEm: Float,
        color: Color,
        alpha: Float,
        blurRadius: Float,
        gain: Float
    ) {
        if (alpha <= 0f || fontSizePx <= 0f) return
        val text = layout.layoutInput.text.text
        if (text.isEmpty()) return
        val key = (blurRadius * 2f).toInt()
        if (key != blurKey) {
            blurKey = key
            paint.maskFilter = if (blurRadius >= 0.5f) {
                android.graphics.BlurMaskFilter(blurRadius, android.graphics.BlurMaskFilter.Blur.NORMAL)
            } else null
        }
        paint.typeface = typeface
        paint.textSize = fontSizePx
        paint.letterSpacing = letterSpacingEm
        paint.setColor(LyricHdrWindow.extendedColor(color.red, color.green, color.blue, alpha, gain))
        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (line in 0 until layout.lineCount) {
                val start = layout.getLineStart(line)
                val end = layout.getLineEnd(line, visibleEnd = true)
                if (end <= start) continue
                native.drawText(text, start, end, layout.getLineLeft(line), layout.getLineBaseline(line), paint)
            }
        }
    }
}

/** smoothstep((duration - 1000) / 2000): longer notes get the fuller 1.12× swell. */
internal fun flamingoWaveStrength(durationMs: Long): Float {
    val t = ((durationMs - 1000L) / 2000f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
