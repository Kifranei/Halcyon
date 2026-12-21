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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.LyricLine
import androidx.compose.ui.text.AnnotatedString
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
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.parser.isKanjiOrHangul
import com.ella.music.data.parser.isRtlText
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
    text: String,
    words: List<LyricWord>,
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
    lineStartMs: Long = 0L,
    lineEndMs: Long = 0L,
    pronunciation: String = "",
    pronunciationWords: List<LyricWord> = emptyList(),
    rubyBelow: Boolean = false,
    splitRubyByCharacter: Boolean = false,
    rubyStyle: TextStyle? = null,
    showRuby: Boolean = true,
    explicitRubySegments: List<TimedTextPart> = emptyList(),
    outlineColor: Color? = null,
    outlineWidth: Float = 0f,
    glowColor: Color? = null,
    glowRadius: Float = 0f,
    onWordClick: ((Long) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    positionClock: State<Long>? = null,
    onLayoutPlan: ((VocalLayoutPlan) -> Unit)? = null,
    renderStyle: LyricRenderStyle? = null,
    isOpeningMetadata: Boolean = false,
    modifier: Modifier = Modifier
) {
    val sourceWords = remember(text, words, splitRubyByCharacter, pronunciationWords) {
        words.moveLeadingSpacesToPreviousWord().let { source ->
            if (splitRubyByCharacter && !rubySpansAlignWithWords(source, pronunciationWords)) {
                source.splitForAppleMusicRuby()
            } else source
        }
    }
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

    val hasExplicitRuby = remember(sourceWords, explicitRubySegments) {
        sourceWords.any { it.ruby.isNotEmpty() } || explicitRubySegments.any { it.ruby.isNotEmpty() }
    }
    val hasStaticExplicitRuby = sourceWords.isEmpty() && showRuby && rubyStyle != null &&
        explicitRubySegments.any { it.ruby.isNotEmpty() } &&
        !(singleLine && (wordFocusScroll || lineProgressScroll))
    val positionState = positionClock ?: rememberUpdatedState(positionMs)

    // Pure untimed text with no explicit Ruby: render shaped whole-row static text via LyricLayoutEngine.layoutStaticRows.
    if (sourceWords.isEmpty() && !hasStaticExplicitRuby) {
        if (singleLine && wordFocusScroll) {
            WordFocusScrollViewport(
                positionMs = positionState,
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
                words = emptyList(),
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
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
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
                val isMultiRow = staticRows.size > 1
                Column(
                    modifier = Modifier.fillMaxWidth().let { base ->
                        if (isMultiRow) {
                            base.clearAndSetSemantics {
                                this.text = AnnotatedString(text)
                            }
                        } else {
                            base
                        }
                    },
                    horizontalAlignment = rowAlign
                ) {
                    staticRows.forEach { rowText ->
                        val childModifier = if (isMultiRow) {
                            Modifier.fillMaxWidth().clearAndSetSemantics {}
                        } else {
                            Modifier.fillMaxWidth()
                        }
                        if (outlineColor != null && outlineWidth > 0f) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                BasicText(
                                    text = rowText,
                                    style = style.copy(
                                        color = outlineColor,
                                        drawStyle = Stroke(width = outlineWidth),
                                        shadow = null
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}
                                )
                                BasicText(
                                    text = rowText,
                                    style = style.copy(shadow = textGlow),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = childModifier
                                )
                            }
                        } else {
                            BasicText(
                                text = rowText,
                                style = style.copy(shadow = textGlow),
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
    val context = LocalContext.current
    val savedRainbowEnabled by remember(context) {
        SettingsManager.getInstance(context).lyricRainbowEnabled
    }.collectAsState(initial = false)
    val rainbowEnabled = LocalKaraokeRainbowOverride.current ?: savedRainbowEnabled
    val hdrHighlightEnabled by remember(context) {
        SettingsManager.getInstance(context).lyricHdrHighlightEnabled
    }.collectAsState(initial = false)
    val sharedUnsungOpacity by remember(context) {
        SettingsManager.getInstance(context).lyricUnsungOpacity
    }.collectAsState(initial = 36)
    val unsungDimAlpha = unsungAlpha?.coerceIn(0f, 1f) ?: (sharedUnsungOpacity / 100f)

    val planLine = remember(
        text, sourceWords, explicitRubySegments, lineStartMs, lineEndMs,
        pronunciation, pronunciationWords, hasExplicitRuby, isOpeningMetadata
    ) {
        val parts = if (sourceWords.isNotEmpty()) {
            var cursor = 0
            sourceWords.map { w ->
                val start = cursor
                cursor += w.text.length
                TimedTextPart(
                    from = start,
                    until = cursor,
                    text = w.text,
                    startMs = w.startMs,
                    endMs = w.endMs,
                    sourceStartMs = w.startMs,
                    sourceEndMs = w.endMs,
                    ruby = w.ruby
                )
            }
        } else {
            explicitRubySegments
        }
        val pronTrack = if (pronunciation.isNotBlank() || pronunciationWords.isNotEmpty()) {
            var pCursor = 0
            val pronParts = pronunciationWords.map { pw ->
                val pStart = pCursor
                pCursor += pw.text.length
                TimedTextPart(
                    from = pStart,
                    until = pCursor,
                    text = pw.text,
                    startMs = pw.startMs,
                    endMs = pw.endMs,
                    sourceStartMs = pw.startMs,
                    sourceEndMs = pw.endMs
                )
            }
            SelectedCompanionTrack(
                text = pronunciation.ifBlank { pronunciationWords.joinToString(" ") { it.text } },
                parts = pronParts
            )
        } else {
            null
        }
        LyricLine(
            timeMs = lineStartMs,
            endMs = lineEndMs,
            text = text,
            parts = parts,
            hasExplicitWordTiming = sourceWords.isNotEmpty(),
            transliterationTrack = pronTrack,
            isOpeningMetadata = isOpeningMetadata
        )
    }

    val effectiveInlinePron = pronunciation.isNotBlank() || pronunciationWords.isNotEmpty()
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
    val focusGeometry = if (singleLine && wordFocusScroll) {
        remember(planLine.parts.size) { WordFocusGeometry(planLine.parts.size) }
    } else null
    val latestOnLayoutPlan = rememberUpdatedState(onLayoutPlan)
    val hdrTypeface = resolvedTypeface as? android.graphics.Typeface

    if (singleLine) {
        val singlePlan = remember(planLine, effectiveRenderStyle, lyricMeasurer, style.textAlign) {
            LyricLayoutEngine.layoutVocal(
                line = planLine,
                maxWidthPx = 0f,
                style = effectiveRenderStyle,
                measurer = lyricMeasurer,
                singleLine = true,
                textAlign = style.textAlign
            )
        }
        val singleSweep = remember(planLine, singlePlan, effectiveRenderStyle.fauxWordTimingEnabled) {
            LyricLayoutEngine.buildSweepPlan(planLine, singlePlan, effectiveRenderStyle.fauxWordTimingEnabled)
        }
        SideEffect {
            focusGeometry?.let { geo ->
                singlePlan.blocks.forEach { block ->
                    geo.set(block.partIndex, block.bounds.left, block.bounds.width)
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
                onWordClick = onWordClick,
                onLongPress = onLongPress,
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
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
                words = sourceWords,
                geometry = focusGeometry,
                modifier = modifier,
                content = canvasContent
            )
        } else if (lineProgressScroll) {
            LineProgressScrollViewport(
                positionMs = positionState,
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs,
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
            val multiPlan = remember(planLine, maxWidthPx, effectiveRenderStyle, lyricMeasurer, style.textAlign) {
                LyricLayoutEngine.layoutVocal(
                    line = planLine,
                    maxWidthPx = maxWidthPx,
                    style = effectiveRenderStyle,
                    measurer = lyricMeasurer,
                    singleLine = false,
                    textAlign = style.textAlign
                )
            }
            val multiSweep = remember(planLine, multiPlan, effectiveRenderStyle.fauxWordTimingEnabled) {
                LyricLayoutEngine.buildSweepPlan(planLine, multiPlan, effectiveRenderStyle.fauxWordTimingEnabled)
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
                onWordClick = onWordClick,
                onLongPress = onLongPress,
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
    onWordClick: ((Long) -> Unit)?,
    onLongPress: (() -> Unit)?,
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
        Array<MutableList<SweepSegment>>(blockCount) { mutableListOf() }.also { arr ->
            sweepPlan.ruby?.segments?.forEach { seg ->
                if (seg.blockIndex in 0 until blockCount) arr[seg.blockIndex].add(seg)
            }
        }
    }
    val pronSegsByBlock = remember(sweepPlan, blockCount) {
        Array<MutableList<SweepSegment>>(blockCount) { mutableListOf() }.also { arr ->
            sweepPlan.pronunciation?.segments?.forEach { seg ->
                if (seg.blockIndex in 0 until blockCount) arr[seg.blockIndex].add(seg)
            }
        }
    }
    val annotationSemantics = remember(layoutPlan) {
        buildList {
            layoutPlan.blocks.forEach { block ->
                if (block.rubyRuns.isNotEmpty()) {
                    val mergedText = block.rubyRuns.joinToString("") { it.text }
                    val left = block.rubyRuns.minOf { it.bounds.left }
                    val top = block.rubyRuns.minOf { it.bounds.top }
                    val right = block.rubyRuns.maxOf { it.bounds.right }
                    val bottom = block.rubyRuns.maxOf { it.bounds.bottom }
                    add(mergedText to androidx.compose.ui.geometry.Rect(left, top, right, bottom))
                }
                if (block.inlinePronunciationRuns.isNotEmpty()) {
                    val mergedText = block.inlinePronunciationRuns.joinToString("") { it.text }
                    val left = block.inlinePronunciationRuns.minOf { it.bounds.left }
                    val top = block.inlinePronunciationRuns.minOf { it.bounds.top }
                    val right = block.inlinePronunciationRuns.maxOf { it.bounds.right }
                    val bottom = block.inlinePronunciationRuns.maxOf { it.bounds.bottom }
                    add(mergedText to androidx.compose.ui.geometry.Rect(left, top, right, bottom))
                }
            }
        }
    }

    val pointerModifier = if (onWordClick != null || onLongPress != null) {
        Modifier.pointerInput(layoutPlan.wordTargets, onWordClick, onLongPress) {
            detectTapGestures(
                onTap = onWordClick?.let { click ->
                    { offset ->
                        layoutPlan.wordTargets.firstOrNull { offset in it.bounds }?.let { target ->
                            click(target.startMs)
                        }
                    }
                },
                onLongPress = onLongPress?.let { press -> { press() } }
            )
        }
    } else Modifier

    Layout(
        modifier = modifier
            .then(pointerModifier)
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
                    val isUntimedBlock = startMs == null || endMs == null
                    val progress = when {
                        isUntimedBlock -> 1f
                        !active || clock == Long.MIN_VALUE -> 0f
                        bodySeg != null -> bodySeg.fraction(clock)
                        endMs == startMs -> if (clock >= startMs) 1f else 0f
                        else -> ((clock - startMs).toFloat() / (endMs - startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                    }

                    val sustainEndMs = block.sustainEndMs
                    val sustainDurationMs = if (startMs != null && sustainEndMs != null) {
                        (sustainEndMs - startMs).coerceAtLeast(0L)
                    } else 0L
                    val letterCount = bodyLayout.layoutInput.text.length
                    val waveEligible = referenceMotion && sustainEndMs != null &&
                        sustainDurationMs >= 1000L && letterCount in 2..10
                    val waveActive = active && clock != Long.MIN_VALUE && waveEligible &&
                        startMs != null && clock > startMs && clock < sustainEndMs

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
                    if (referenceMotion && sustainEndMs != null && active && clock != Long.MIN_VALUE && startMs != null && !waveEligible) {
                        val amount = ((sustainDurationMs / 1000f).coerceIn(1f, 2f) - 1f) * 0.03f
                        val emphasis = appleReferenceEmphasis(clock - startMs, sustainDurationMs, sustainTailExtended)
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

                        val envelope = if (sustainEndMs != null && active && clock != Long.MIN_VALUE && startMs != null) {
                            if (referenceMotion) {
                                appleReferenceEmphasis(clock - startMs, sustainDurationMs, sustainTailExtended)
                            } else if (clock in startMs until sustainEndMs) {
                                val p = ((clock - startMs).toFloat() / sustainDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                                if (p < 0.7f) sin((p / 0.7f) * (PI.toFloat() / 2f))
                                else cos(((p - 0.7f) / 0.3f) * (PI.toFloat() / 2f))
                            } else 0f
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

                        val rowWidth = layoutPlan.rows.getOrNull(block.rowIndex)?.widthPx ?: layoutPlan.totalWidthPx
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
                                            }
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
                            if (waveActive && startMs != null) {
                                val elapsed = clock - startMs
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
                        fun drawAnnotationRuns(
                            runs: List<PlacedAnnotationRun>,
                            segs: List<SweepSegment>
                        ) {
                            runs.forEachIndexed { runIdx, run ->
                                val runLayout = run.layoutResult ?: return@forEachIndexed
                                val seg = segs.getOrNull(runIdx)
                                val runUntimed = seg == null && run.startMs == null && isUntimedBlock
                                val frac = when {
                                    runUntimed -> 1f
                                    !active || clock == Long.MIN_VALUE -> 0f
                                    seg != null -> seg.fraction(clock)
                                    run.startMs != null && run.endMs != null && run.endMs > run.startMs ->
                                        ((clock - run.startMs).toFloat() / (run.endMs - run.startMs)).coerceIn(0f, 1f)
                                    else -> progress
                                }
                                withTransform({ translate(left = run.bounds.left, top = run.bounds.top) }) {
                                    val rw = runLayout.size.width.toFloat()
                                    val rh = runLayout.size.height.toFloat()
                                    when {
                                        frac <= 0f -> drawText(textLayoutResult = runLayout, color = rubyDimColor)
                                        frac >= 1f -> drawText(textLayoutResult = runLayout, color = rubyBaseColor)
                                        else -> {
                                            drawText(textLayoutResult = runLayout, color = rubyDimColor)
                                            val edge = if (run.isRtl) rw * (1f - frac) else rw * frac
                                            clipRect(
                                                left = if (run.isRtl) edge else 0f,
                                                top = 0f,
                                                right = if (run.isRtl) rw else edge,
                                                bottom = rh
                                            ) {
                                                drawText(textLayoutResult = runLayout, color = rubyBaseColor)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (block.rubyRuns.isNotEmpty()) {
                            drawAnnotationRuns(block.rubyRuns, rubySegsByBlock[blockIndex])
                        }
                        if (block.inlinePronunciationRuns.isNotEmpty()) {
                            drawAnnotationRuns(block.inlinePronunciationRuns, pronSegsByBlock[blockIndex])
                        }
                    }
                }
            },
        content = {
            annotationSemantics.forEach { (label, _) ->
                Box(Modifier.clearAndSetSemantics { this.text = AnnotatedString(label) })
            }
        }
    ) { measurables, constraints ->
        val w = layoutPlan.totalWidthPx.roundToInt().coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = layoutPlan.totalHeightPx.roundToInt().coerceIn(constraints.minHeight, constraints.maxHeight)
        val placeables = measurables.mapIndexed { idx, measurable ->
            val bounds = annotationSemantics[idx].second
            val bw = bounds.width.roundToInt().coerceAtLeast(0)
            val bh = bounds.height.roundToInt().coerceAtLeast(0)
            measurable.measure(androidx.compose.ui.unit.Constraints.fixed(bw, bh)) to bounds
        }
        layout(w, h) {
            placeables.forEach { (placeable, bounds) ->
                placeable.place(bounds.left.roundToInt(), bounds.top.roundToInt())
            }
        }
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
    words: List<LyricWord>,
    geometry: WordFocusGeometry? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val viewportWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
        var contentWidthPx by remember(lineStartMs, lineEndMs) { mutableIntStateOf(0) }
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        // The geometry arrays are live references mutated by the units' layout pass, so this
        // spec only needs rebuilding when the words, line or viewport change.
        val spec = remember(words, lineStartMs, lineEndMs, viewportWidthPx, contentWidthPx) {
            LyricWordFocusScrollSpec(
                viewportWidthPx = viewportWidthPx,
                contentWidthPx = contentWidthPx.toFloat(),
                wordLeftsPx = geometry?.lefts ?: FloatArray(0),
                wordWidthsPx = geometry?.widths ?: FloatArray(0),
                words = words,
                lineStartMs = lineStartMs,
                lineEndMs = lineEndMs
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

@Composable
private fun AppleMusicTimedWordRows(
    textAlign: TextAlign,
    rubyBelow: Boolean = false,
    breakBefore: BooleanArray = BooleanArray(0),
    texts: List<String> = emptyList(),
    onRowsMeasured: ((List<Pair<Float, Float>>, List<IntRange>, Float, Float) -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        val availableWidth = constraints.maxWidth
            .takeUnless { it == androidx.compose.ui.unit.Constraints.Infinity }
            ?: measurables.sumOf { it.maxIntrinsicWidth(constraints.maxHeight) }
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = availableWidth)
        val placeables = measurables.map { it.measure(childConstraints) }
        val breaks = if (breakBefore.size == placeables.size) {
            breakBefore
        } else {
            BooleanArray(placeables.size) { true }
        }
        val rowRanges = balancedLyricRows(
            widths = placeables.map { it.width }.toIntArray(),
            breakBefore = breaks,
            availableWidth = availableWidth, texts = texts
        )
        val rows = rowRanges.map { range -> placeables.slice(range) }
        fun androidx.compose.ui.layout.Placeable.bodyBaseline(): Int =
            this[androidx.compose.ui.layout.LastBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: height
        val rowBaselines = rows.map { row -> row.maxOf { it.bodyBaseline() } }
        val rowHeights = rows.mapIndexed { index, row -> rowBaselines[index] + row.maxOf { it.height-it.bodyBaseline() } }
        val plan = LayoutPlan(rowRanges, rowRanges.map { range -> range.sumOf { placeables[it].width } }, rowBaselines)
        val rowWidths = plan.widths

        val layoutWidth = availableWidth.coerceIn(constraints.minWidth, constraints.maxWidth)
        val layoutHeight = rowHeights.sum().coerceIn(constraints.minHeight, constraints.maxHeight)
        if (onRowsMeasured != null) {
            var cursorY = 0f
            val rowBounds = rowHeights.map { h ->
                val top = cursorY
                cursorY += h.toFloat()
                top to cursorY
            }
            onRowsMeasured(rowBounds, rowRanges, layoutWidth.toFloat(), layoutHeight.toFloat())
        }
        layout(layoutWidth, layoutHeight) {
            var y = 0
            rows.indices.forEach { rowIndex ->
                val rowWidth = rowWidths[rowIndex]
                var x = when (textAlign) {
                    TextAlign.End -> (layoutWidth - rowWidth).coerceAtLeast(0)
                    TextAlign.Center -> ((layoutWidth - rowWidth) / 2).coerceAtLeast(0)
                    else -> 0
                }
                rows[rowIndex].forEach { placeable ->
                    // Bottom-align when ruby is above so furigana grows upward without dropping the kanji.
                    // Top-align when ruby is below so furigana grows downward without raising the kanji.
                    val placeableY = y + plan.baselines[rowIndex] - placeable.bodyBaseline()
                    placeable.placeRelative(x, placeableY)
                    x += placeable.width
                }
                y += rowHeights[rowIndex]
            }
        }
    }
}

@Composable
private fun AppleMusicKaraokeWord(
    renderWord: AppleMusicRenderWord,
    positionMs: State<Long>,
    active: Boolean,
    baseStyle: TextStyle,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    wordLiftScale: Float = 1f,
    sustainGlowScale: Float = 1f,
    unsungAlpha: Float = DefaultKaraokeDimAlphaFactor,
    outlineColor: Color? = null,
    outlineWidth: Float = 0f,
    glowColor: Color? = null,
    glowRadius: Float = 0f,
    rainbowEnabled: Boolean = false,
    hdrHighlightEnabled: Boolean = false,
    ruby: String = "",
    rubyWords: List<LyricWord> = emptyList(),
    rubyStyle: TextStyle? = null,
    rubyBelow: Boolean = false,
    onWordClick: ((Long) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    /** Shared per-line geometry for the word-focus scrolling viewport (#815 ⑥-②). */
    focusGeometry: WordFocusGeometry? = null,
    focusIndex: Int = 0
) {
    val referenceMotion = LocalReferenceLyricMotion.current
    val sustainTailExtended = LocalLyricSustainTailExtended.current
    val word = renderWord.word
    var leftRoom by remember { mutableFloatStateOf(0f) }
    var rightRoom by remember { mutableFloatStateOf(0f) }
    // 整句彩虹 is painted from the lyric line's own width, so each unit needs to know where its
    // box sits inside that line. Only the active rainbow line subscribes: dim lines keep their
    // cheap layer-only motion.
    val lineGeometry = remember { KaraokeLineGeometry() }
    val glyphLayout = remember { KaraokeGlyphLayout() }
    val rubyContent: @Composable () -> Unit = {
        if (ruby.isNotBlank() && rubyStyle != null) {
            val tracking = when {
                ruby.length >= 5 -> (-0.55).sp
                ruby.length >= 4 -> (-0.30).sp
                else -> (-0.10).sp
            }
            val scaledRubyStyle = if (ruby.length >= 5) {
                rubyStyle.copy(
                    fontSize = rubyStyle.fontSize * 0.88f,
                    letterSpacing = tracking
                )
            } else {
                rubyStyle.copy(letterSpacing = tracking)
            }
            TimedReadingText(
                text = ruby,
                words = if (word.ruby.isEmpty()) rubyWords else remember(word) { word.ruby.timedReadingWords() },
                position = positionMs,
                active = active,
                style = scaledRubyStyle,
                unsungAlpha = unsungAlpha
            )
        }
    }
    Layout(
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                val parent = coordinates.parentLayoutCoordinates
                if (parent != null) {
                    val x = parent.localPositionOf(coordinates, Offset.Zero).x
                    leftRoom = x.coerceAtLeast(0f)
                    rightRoom = (parent.size.width - x - coordinates.size.width).coerceAtLeast(0f)
                    if (rainbowEnabled) {
                        lineGeometry.offsetX = x
                        lineGeometry.boxWidth = coordinates.size.width.toFloat()
                        lineGeometry.width = parent.size.width.toFloat()
                    }
                    // Plain (non-snapshot) write: only the layout phase lands here; the
                    // word-focus layer reads the live arrays on every frame.
                    focusGeometry?.set(focusIndex, x, coordinates.size.width.toFloat())
                }
            }
            .then(
                if (onWordClick != null) {
                    Modifier.pointerInput(word.startMs, onWordClick, onLongPress) {
                        detectTapGestures(
                            onTap = { onWordClick(renderWord.seekStartMs) },
                            onLongPress = onLongPress?.let { press -> { press() } }
                        )
                    }
                } else Modifier
            )
            // The reference renderer moves each word independently by 6% of the text size (at
            // least 5 px), then adds only a 3% bottom-anchored scale during the held-note phase.
            // Keeping the transform on the word rather than the whole line is what creates the
            // floating vocal feel. Reading the clock inside the layer block keeps the lift on the
            // layer phase, so a 20-word line no longer recomposes 20 subtrees per frame.
            .graphicsLayer {
                translationY = if (referenceMotion && wordLiftEnabled && active) {
                    -2.dp.toPx() * appleReferenceWordLift((positionMs.value - word.startMs).coerceAtLeast(0L)) * wordLiftScale.coerceIn(0f, 1f)
                } else -appleMusicKaraokeLiftPx(
                    wordLiftEnabled = wordLiftEnabled,
                    textSizePx = baseStyle.fontSize.toPx(),
                    progress = renderWord.karaokeProgress(if (active) positionMs.value else 0L, active),
                    wordLiftScale = wordLiftScale
                )
                scaleX = 1f
                scaleY = 1f
                if (referenceMotion && renderWord.sustainEndMs != null && active &&
                    !flamingoWaveEligible(referenceMotion, renderWord, word.text.length)) {
                    val duration = renderWord.sustainDurationMs
                    val amount = ((duration / 1000f).coerceIn(1f, 2f) - 1f) * .03f
                    val emphasis = appleReferenceEmphasis(positionMs.value - word.startMs, duration, sustainTailExtended)
                    scaleX = 1f + amount * emphasis * sustainGlowScale.coerceIn(0f, 1f)
                    scaleY = scaleX
                }
                // Preserve line wrapping and spacing. Only nudge an enlarged edge word inward.
                if (size.width > 0f) {
                    scaleX = scaleX.coerceAtMost(1f + (leftRoom + rightRoom) / size.width)
                }
                val overflow = size.width * (scaleX - 1f) / 2f
                translationX = (overflow - leftRoom).coerceAtLeast(0f) -
                    (overflow - rightRoom).coerceAtLeast(0f)
                transformOrigin = TransformOrigin(0.5f, if (rubyBelow) 0f else 1f)
            },
        content = {
            AppleMusicKaraokeGlyphs(
                renderWord = renderWord,
                positionMs = positionMs,
                active = active,
                baseStyle = baseStyle,
                contentColor = contentColor,
                sustainGlowScale = sustainGlowScale,
                unsungAlpha = unsungAlpha,
                layoutCache = glyphLayout,
                outlineColor = outlineColor,
                outlineWidth = outlineWidth,
                glowColor = glowColor,
                glowRadius = glowRadius,
                rainbowEnabled = rainbowEnabled,
                hdrHighlightEnabled = hdrHighlightEnabled,
                lineGeometry = lineGeometry
            )
            rubyContent()
        }
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val glyphs = measurables.first().measure(loose)
        val reading = measurables.getOrNull(1)?.measure(loose)
        val width = constraints.constrainWidth(maxOf(glyphs.width, reading?.width ?: 0))
        val readingHeight = reading?.height ?: 0
        val height = constraints.constrainHeight(glyphs.height + readingHeight)
        val glyphX = (width - glyphs.width) / 2
        // Inter-word spaces and edge punctuation stay in the karaoke unit, but must not
        // shift the reading away from the visible "So"/kanji glyphs.
        val center = glyphLayout.value?.visibleTextCenterX() ?: (glyphs.width / 2f)
        val readingX = (glyphX + center - (reading?.width ?: 0) / 2f).roundToInt()
            .coerceIn(0, (width - (reading?.width ?: 0)).coerceAtLeast(0))
        val baselineOffset = if (rubyBelow) 0 else readingHeight
        val firstBaseline = glyphs[androidx.compose.ui.layout.FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: glyphs.height
        val lastBaseline = glyphs[androidx.compose.ui.layout.LastBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: glyphs.height
        layout(width, height, alignmentLines = mapOf(
            androidx.compose.ui.layout.FirstBaseline to firstBaseline + baselineOffset,
            androidx.compose.ui.layout.LastBaseline to lastBaseline + baselineOffset)) {
            glyphs.place(glyphX, if (rubyBelow) 0 else readingHeight)
            reading?.place(readingX, if (rubyBelow) glyphs.height else 0)
        }
    }
}

private fun TextLayoutResult.visibleTextCenterX(): Float {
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

/**
 * Where one karaoke unit sits inside its lyric line.
 *
 * The whole-line 七彩 gradient needs the line's pixel width and the unit's left edge, both of
 * which the line's layout already knows. They stay snapshot state rather than plain fields so a
 * unit that moves (a re-wrap, a scroll) still repaints its slice of the spectrum. Only the active
 * rainbow line reads them, so the extra invalidation stays inside drawing.
 */
internal class KaraokeLineGeometry {
    var offsetX by mutableFloatStateOf(0f)
    var width by mutableFloatStateOf(0f)
    var boxWidth by mutableFloatStateOf(0f)
}

/** Holds the last measured paragraph so the draw phase can reuse it without re-laying out text. */
private class KaraokeGlyphLayout {
    var value: TextLayoutResult? = null
    var sweep: SweepTrack? = null
    var segmented: Boolean = false
    var fontIdentity: Any? = null
}

/**
 * One karaoke unit, measured once and repainted from the playback clock.
 *
 * The previous renderer stacked up to four [BasicText] children per word and rebuilt their
 * [TextStyle]s from `positionMs` on every frame, so an active line re-entered composition — and
 * the sweeping word re-entered text layout — 120 times a second. Every visual pass is kept here
 * (dim base, feathered sweep, sustain halo and its travelling sheen, held-note glow); they are
 * simply issued as `drawText` calls against one cached [TextLayoutResult], which is the one thing
 * that must not be recomputed per frame.
 */
@Composable
private fun AppleMusicKaraokeGlyphs(
    renderWord: AppleMusicRenderWord,
    positionMs: State<Long>,
    active: Boolean,
    baseStyle: TextStyle,
    contentColor: Color,
    sustainGlowScale: Float,
    unsungAlpha: Float,
    layoutCache: KaraokeGlyphLayout,
    outlineColor: Color? = null,
    outlineWidth: Float = 0f,
    glowColor: Color? = null,
    glowRadius: Float = 0f,
    rainbowEnabled: Boolean = false,
    hdrHighlightEnabled: Boolean = false,
    lineGeometry: KaraokeLineGeometry? = null
) {
    val referenceMotion = LocalReferenceLyricMotion.current
    val sustainTailExtended = LocalLyricSustainTailExtended.current
    val word = renderWord.word
    // The parent layout owns hard row breaks; the glyph leaf must not add an empty row.
    val glyphText = word.text.trimEnd('\r', '\n')
    val measurer = rememberTextMeasurer()
    val cache = layoutCache
    val baseAlpha = baseStyle.color.alpha
    val bright = contentColor.copy(alpha = baseAlpha)
    val dimFactor = unsungAlpha.coerceIn(0f, 1f)
    val dim = contentColor.copy(alpha = baseAlpha * dimFactor)
    val sustainDurationMs = renderWord.sustainDurationMs
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl || word.text.isRtlText()
    val useRainbow = rainbowEnabled && active
    val maskedGlow = if (glowColor != null && glowRadius > 0f) rememberGraphicsLayer() else null
    val trailSustainGlowScale = sustainGlowScale
    // lyric_hdr_highlight_enabled: ~1.5× sustain glow / bright highlight (settings summary).
    val effectiveSustainGlowScale = if (hdrHighlightEnabled) {
        (trailSustainGlowScale * LyricHdrBrightnessRatio).coerceAtMost(2.2f)
    } else {
        trailSustainGlowScale
    }
    val glowCap = if (hdrHighlightEnabled) 2.2f else 1.5f
    val hdrHalo = remember { HdrGlyphHalo() }
    val fontFamilyResolver = androidx.compose.ui.platform.LocalFontFamilyResolver.current
    // The HDR halo draws the real glyphs natively, so it needs the same typeface as the text.
    val resolvedTypeface = remember(fontFamilyResolver, baseStyle.fontFamily, baseStyle.fontWeight, baseStyle.fontStyle, baseStyle.fontSynthesis) {
        fontFamilyResolver.resolve(baseStyle.fontFamily,
            baseStyle.fontWeight ?: androidx.compose.ui.text.font.FontWeight.Normal,
            baseStyle.fontStyle ?: androidx.compose.ui.text.font.FontStyle.Normal,
            baseStyle.fontSynthesis ?: androidx.compose.ui.text.font.FontSynthesis.All)
    }.value
    val hdrTypeface = resolvedTypeface as? android.graphics.Typeface

    // Body of one full-word karaoke draw; reused per letter by the Flamingo sustain wave below.
    val drawKaraokeWord: androidx.compose.ui.graphics.drawscope.DrawScope.(androidx.compose.ui.text.TextLayoutResult) -> Unit = { layout ->
            // Inactive words have static fill/lift. Do not subscribe every off-focus glyph
            // layer to the 60 Hz playback clock; active rainbow/glow/lift keep their cadence.
            val clock = if (active) positionMs.value else 0L
            val progress = renderWord.karaokeProgress(clock, active)
            if (outlineColor != null && outlineWidth > 0f) {
                drawText(
                    textLayoutResult = layout,
                    color = outlineColor,
                    drawStyle = Stroke(width = outlineWidth)
                )
            }
            val envelope = if (referenceMotion && active && renderWord.sustainEndMs != null) {
                appleReferenceEmphasis(clock - word.startMs, renderWord.sustainDurationMs, sustainTailExtended)
            } else renderWord.sustainGlowAlpha(clock, active)
            val glow = envelope * effectiveSustainGlowScale.coerceIn(0f, glowCap)
            val fontSizePx = baseStyle.fontSize.toPx().coerceAtLeast(1f)
            val wordWidth = layout.size.width.toFloat().coerceAtLeast(1f)
            val feather = if (referenceMotion) {
                (30.dp.toPx() / wordWidth).coerceIn(0.15f, 1f)
            } else DefaultKaraokeFeather
            val revealStops = karaokeHaloMaskStops(progress, isRtl, feather)

            // Blur the already-revealed glyph, never a shadow of the complete word. Blurring
            // first exposed golden contours ahead of the pale fill, especially on CJK units.
            if (maskedGlow != null && glowColor != null && progress > 0f) {
                val padding = kotlin.math.ceil(glowRadius * 3f).toInt()
                val glyphY = layout.size.height.toFloat()
                maskedGlow.compositingStrategy = CompositingStrategy.Offscreen
                maskedGlow.renderEffect = if (android.os.Build.VERSION.SDK_INT >= 31)
                    BlurEffect(glowRadius, glowRadius, TileMode.Decal) else null
                maskedGlow.record(size = IntSize(layout.size.width + padding * 2, layout.size.height * 3)) {
                    drawText(textLayoutResult = layout, color = glowColor.copy(alpha = glowColor.alpha * baseAlpha),
                        topLeft = Offset(padding.toFloat(), glyphY))
                    drawRect(Brush.horizontalGradient(
                        colorStops = revealStops.map { (x, color) -> x to color.copy(alpha = color.alpha * color.alpha) }.toTypedArray(),
                        startX = padding.toFloat(), endX = padding + wordWidth), blendMode = BlendMode.DstIn)
                }
                withTransform({ translate(-padding.toFloat(), -glyphY) }) { drawLayer(maskedGlow) }
            }
            if (glow > 0f && progress > 0f) {
                val haloWidth = layout.size.width.toFloat().coerceAtLeast(1f)
                val haloBounds = androidx.compose.ui.geometry.Rect(
                    -24.dp.toPx(), -layout.size.height.toFloat(),
                    haloWidth + 24.dp.toPx(), layout.size.height * 2f
                )
                val haloCanvas = drawContext.canvas
                haloCanvas.saveLayer(haloBounds, androidx.compose.ui.graphics.Paint())
                try {
                    // Only the sung letters contribute to a held-note halo.
                    val durationScale = ((sustainDurationMs - 600L).coerceAtLeast(0L) / 2_400f)
                        .coerceIn(0f, 1f)
                    val hdrGain = if (hdrHighlightEnabled && active) LyricHdrWindow.gain.floatValue else 1f
                    if (hdrGain > 1.01f) {
                        // Real HDR: Compose text shadows are clamped to 8-bit sRGB, so draw the halo from the
                        // glyph outlines with an extended-range colour that exceeds SDR white.
                        hdrHalo.draw(
                            scope = this,
                            layout = layout,
                            typeface = hdrTypeface,
                            fontSizePx = baseStyle.fontSize.toPx(),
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
                            textLayoutResult = layout,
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
                                startX = 0f, endX = haloWidth
                            ),
                            topLeft = haloBounds.topLeft, size = haloBounds.size,
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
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
            // 整句彩虹: one 七彩 sweep belongs to the whole lyric line, so a unit paints the slice of
            // that spectrum its own box covers instead of restarting ROYGBIV on every character.
            // These are draw-phase reads of layout facts, so a scrolling line never recomposes.
            // Read the geometry only for a rainbow line: writes would otherwise invalidate the
            // drawing of dim lines that never look at it.
            val lineWidth = if (useRainbow) lineGeometry?.width ?: 0f else 0f
            val lineRainbow = useRainbow && lineWidth > wordWidth + 0.5f
            val lineOffsetX = if (lineRainbow) {
                // Ruby can make the word box wider than its glyph run; keep the spectrum aligned
                // with the glyphs that are actually painted.
                (lineGeometry?.offsetX ?: 0f) +
                    ((lineGeometry?.boxWidth ?: wordWidth) - wordWidth).coerceAtLeast(0f) / 2f
            } else {
                0f
            }
            val fillColor = if (useRainbow) {
                karaokeRainbowColor(0.5f, baseAlpha).withHdrHighlightBoost(hdrHighlightEnabled)
            } else {
                bright.withHdrHighlightBoost(hdrHighlightEnabled && active)
            }
            val rainbowAlpha = if (hdrHighlightEnabled) {
                (baseAlpha * LyricHdrBrightnessRatio).coerceAtMost(1f)
            } else {
                baseAlpha
            }
            when {
                progress <= 0f -> drawText(textLayoutResult = layout, color = dim)
                progress >= 1f -> {
                    if (useRainbow) {
                        drawText(
                            textLayoutResult = layout,
                            brush = if (lineRainbow) {
                                karaokeRainbowLineBrush(
                                    alpha = rainbowAlpha,
                                    lineWidth = lineWidth,
                                    lineOffsetX = lineOffsetX,
                                    isRtl = isRtl
                                )
                            } else {
                                karaokeRainbowBrush(
                                    alpha = rainbowAlpha,
                                    wordWidth = wordWidth,
                                    isRtl = isRtl
                                )
                            },
                            shadow = glowShadow
                        )
                    } else {
                        drawText(
                            textLayoutResult = layout,
                            color = fillColor,
                            shadow = glowShadow
                        )
                    }
                }
                cache.segmented -> {
                    drawText(textLayoutResult = layout, color = dim)
                    val mask = androidx.compose.ui.graphics.Path()
                    cache.sweep?.segments?.forEach { segment ->
                        val fraction = segment.fraction((progress * 1_000_000).toLong())
                        if (fraction > 0f) {
                            val rect = segment.bounds
                            val edge = if (segment.rtl) rect.right - rect.width * fraction else rect.left + rect.width * fraction
                            mask.addRect(androidx.compose.ui.geometry.Rect(if (segment.rtl) edge else rect.left, rect.top,
                                if (segment.rtl) rect.right else edge, rect.bottom))
                        }
                    }
                    clipPath(mask) {
                        drawText(textLayoutResult = layout, color = fillColor, shadow = glowShadow)
                    }
                }
                else -> {
                    drawText(textLayoutResult = layout, color = dim)
                    // Paint the bright glyph through exactly the same reveal mask as its halo.
                    // Reference motion still controls lift/breathe; it cannot advance the fill edge.
                    val fillCanvas = drawContext.canvas
                    fillCanvas.saveLayer(
                        androidx.compose.ui.geometry.Rect(0f, -layout.size.height.toFloat(), wordWidth, layout.size.height * 2f),
                        androidx.compose.ui.graphics.Paint()
                    )
                    try {
                        if (useRainbow) {
                            drawText(
                                textLayoutResult = layout,
                                brush = if (lineRainbow) karaokeRainbowLineBrush(
                                    rainbowAlpha, lineWidth, lineOffsetX, isRtl
                                ) else karaokeRainbowBrush(rainbowAlpha, wordWidth, isRtl)
                            )
                        } else {
                            drawText(textLayoutResult = layout, color = fillColor)
                        }
                        drawRect(
                            brush = Brush.horizontalGradient(colorStops = revealStops, startX = 0f, endX = wordWidth),
                            topLeft = Offset(0f, -layout.size.height.toFloat()),
                            size = androidx.compose.ui.geometry.Size(wordWidth, layout.size.height * 3f),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn
                        )
                    } finally {
                        fillCanvas.restore()
                    }
                }
            }
    }
    Layout(
        modifier = Modifier.drawBehind {
            val layout = cache.value ?: return@drawBehind
            val waveClock = if (active) positionMs.value else 0L
            val letterCount = layout.layoutInput.text.length
            if (!(active && flamingoWaveActiveAt(referenceMotion, renderWord, letterCount, waveClock))) {
                if (glowColor != null && glowRadius > 0f) {
                    // A completed word's wide golden shadow must not tint the next unsung
                    // word. Keep the vertical bloom while confining it to this timed unit.
                    clipRect(left = 0f, top = -size.height, right = size.width, bottom = size.height * 2f) {
                        drawKaraokeWord(layout)
                    }
                } else drawKaraokeWord(layout)
                return@drawBehind
            }
            // Flamingo sustain wave: each letter swells in turn (sin² bell over 68% of the word,
            // starts spread over the other 32%), so the swell sweeps across and the last letter
            // settles exactly at the word end — the "甩尾" after the breathe.
            val durationMs = renderWord.sustainDurationMs
            val elapsed = waveClock - word.startMs
            val strength = flamingoWaveStrength(durationMs) * sustainGlowScale.coerceIn(0f, 1f)
            val liftPx = 1.dp.toPx()
            for (index in 0 until letterCount) {
                val box = layout.getBoundingBox(index)
                val left = if (index == 0) 0f else box.left
                val right = if (index == letterCount - 1) size.width else box.right
                if (right <= left) continue
                val bell = flamingoLetterEmphasis(elapsed, durationMs, index, letterCount)
                val scale = 1f + (0.06f + 0.06f * strength) * bell * strength.coerceAtLeast(0.35f)
                clipRect(left = left, top = -size.height, right = right, bottom = size.height * 2f) {
                    withTransform({
                        translate(top = -liftPx * bell * strength)
                        scale(scale, scale, pivot = Offset((box.left + box.right) / 2f, box.bottom))
                    }) {
                        drawKaraokeWord(layout)
                    }
                }
            }
        }
    ) { _, constraints ->
        val cached = cache.value
        val layout = if (
            cached != null &&
            cached.layoutInput.text.text == glyphText && cache.fontIdentity === resolvedTypeface &&
            cached.layoutInput.style == baseStyle &&
            cached.layoutInput.constraints == constraints &&
            cached.layoutInput.layoutDirection == layoutDirection &&
            cached.layoutInput.density.density == density &&
            cached.layoutInput.density.fontScale == fontScale
        ) {
            cached
        } else {
            com.ella.music.player.LyricRenderMetrics.measured()
            measurer.measure(
                text = glyphText,
                style = baseStyle,
                overflow = TextOverflow.Clip,
                constraints = constraints,
                layoutDirection = layoutDirection,
                density = this
            ).also {
                cache.value = it
                cache.fontIdentity = resolvedTypeface
                cache.sweep = buildSweepTrack(it, listOf(ReadingSpan(0, glyphText.length, 0, 1_000_000)))
                cache.segmented = it.lineCount > 1 || cache.sweep!!.segments.map { segment -> segment.rtl }.distinct().size > 1
            }
        }
        layout(layout.size.width, layout.size.height, alignmentLines = mapOf(
            androidx.compose.ui.layout.FirstBaseline to layout.firstBaseline.roundToInt(),
            androidx.compose.ui.layout.LastBaseline to layout.lastBaseline.roundToInt())) {}
    }
}

internal fun AppleMusicRenderWord.karaokeProgress(positionMs: Long, active: Boolean): Float =
    if (active) {
        if (word.endMs == word.startMs) {
            if (positionMs >= word.startMs) 1f else 0f
        } else {
            ((positionMs - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1L))
                .coerceIn(0f, 1f)
        }
    } else {
        0f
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

internal fun rubiesForTimedWords(
    words: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    pronunciation: String
): List<String> {
    if (words.isEmpty()) return emptyList()
    val blanks = List(words.size) { "" }
    val rubyWords = pronunciationWords
        .map { it.copy(text = it.text.trim()) }
        .filter { it.text.isNotBlank() && it.endMs > it.startMs }
    val rubyText = pronunciation.trim()
    if (rubyWords.isEmpty() && rubyText.isBlank()) return blanks

    if (rubyWords.isNotEmpty()) {
        groupRubySpansByWord(words, rubyWords)?.let { return it }
        val spansAllWords = rubyWords.size == 1 &&
            words.size > 1 &&
            words.all { word -> timedRangesOverlap(word, rubyWords.first()) }
        if (spansAllWords) {
            return attachRubyByCorrespondence(words, rubyWords.first().text)
        }
        val assigned = assignRubySpansToWords(words, rubyWords)
        if (assigned.any { it.isNotBlank() }) return assigned
        return attachRubyByCorrespondence(words, rubyWords.joinToString("") { it.text })
    }
    return attachRubyByCorrespondence(words, rubyText)
}

/**
 * Groups timed readings under whole words when they line up with them: every reading lies inside
 * one word, and each word's readings together start and end with that word (within [toleranceMs]).
 * A Latin word's trailing punctuation may extend its display timing beyond its reading.
 * A word may carry several readings ("ima" + "mo" over "今も"); they are joined with a space.
 * Returns null when the readings do not follow word boundaries.
 */
internal fun groupRubySpansByWord(
    words: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    toleranceMs: Long = 25L
): List<String>? = alignedRubyWords(words, pronunciationWords, toleranceMs)
    ?.map { group -> group.joinToString(" ") { it.text } }

internal fun List<LyricRubyPart>.timedReadingWords(): List<LyricWord> = map { part ->
    val from = part.startMs ?: 0L
    val until = if (part.startMs != null && part.endMs != null) part.endMs else from
    LyricWord(part.text, from, until)
}

internal fun alignedRubyWords(
    words: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    toleranceMs: Long
): List<List<LyricWord>>? {
    val rubies = pronunciationWords
        .map { it.copy(text = it.text.trim()) }
        .filter { it.text.isNotBlank() && it.endMs > it.startMs }
    if (rubies.isEmpty() || words.isEmpty()) return null
    val grouped = List(words.size) { mutableListOf<LyricWord>() }
    for (ruby in rubies) {
        val candidates = words.indices.filter { i ->
            val trailingEnd = maxOf(words[i].endMs, words.getOrNull(i + 1)?.startMs ?: words[i].endMs)
            ruby.startMs >= words[i].startMs - toleranceMs && ruby.startMs < words[i].endMs + toleranceMs &&
                ruby.endMs <= trailingEnd + toleranceMs
        }
        val exact = candidates.filter { i -> ruby.endMs <= words[i].endMs + toleranceMs }
        val owner = exact.singleOrNull() ?: candidates.singleOrNull() ?: return null
        grouped[owner] += ruby
    }

    grouped.forEachIndexed { i, group ->
        if (group.isEmpty()) return@forEachIndexed
        if (kotlin.math.abs(group.first().startMs - words[i].startMs) > toleranceMs) return null
        val end = group.last().endMs
        val inTrailingPause = end >= words[i].endMs && end <= (words.getOrNull(i+1)?.startMs ?: words[i].endMs) + toleranceMs
        if (kotlin.math.abs(end - words[i].endMs) > toleranceMs && !inTrailingPause) {
            val text = words[i].text.trim()
            val stem = text.dropLastWhile { it.isLyricPunctuation() }
            val punctuatedLatinWord = stem.length < text.length &&
                stem.any { it.isAppleMusicLatinLetter() } &&
                stem.all { it.isLetterOrDigit() || it in "'’-" }
            if (!punctuatedLatinWord) return null
        }
    }
    return grouped
}

/** True when timed readings follow whole-word boundaries and must not be redistributed per character. */
internal fun rubySpansAlignWithWords(
    words: List<LyricWord>,
    pronunciationWords: List<LyricWord>,
    toleranceMs: Long = 25L
): Boolean = groupRubySpansByWord(words, pronunciationWords, toleranceMs) != null

internal fun assignRubySpansToWords(
    words: List<LyricWord>,
    rubyWords: List<LyricWord>
): List<String> {
    if (rubyWords.size == words.size) return rubyWords.map { it.text }
    val result = MutableList(words.size) { "" }
    val usedWords = BooleanArray(words.size)
    rubyWords.forEach { ruby ->
        val match = words.indices
            .filter { index -> !usedWords[index] }
            .maxWithOrNull(
                compareBy<Int> { overlapMs(words[it], ruby) }
                    .thenBy { -kotlin.math.abs(words[it].startMs - ruby.startMs) }
            )
            ?.takeIf { index ->
                overlapMs(words[index], ruby) > 0L ||
                    kotlin.math.abs(words[index].startMs - ruby.startMs) <= 25L
            }
        if (match != null) {
            usedWords[match] = true
            result[match] = ruby.text
        }
    }
    return result
}

private fun attachRubyBySyllables(words: List<LyricWord>, reading: String): List<String> {
    val tokens = reading.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return List(words.size) { "" }

    val charToWord = mutableListOf<Int>()
    val surface = buildString {
        words.forEachIndexed { index, word ->
            word.text.forEach { character ->
                append(character)
                charToWord += index
            }
        }
    }
    val rubyByWord = MutableList(words.size) { mutableListOf<String>() }
    var sIdx = 0
    var tIdx = 0

    while (sIdx < surface.length) {
        val character = surface[sIdx]
        if (character.isWhitespace()) {
            sIdx++
            continue
        }

        if (character.isKanjiOrHangul()) {
            var runEnd = sIdx + 1
            while (runEnd < surface.length && surface[runEnd].isKanjiOrHangul()) {
                runEnd++
            }
            val runLength = runEnd - sIdx

            // Look ahead for the next Latin anchor in surface
            var nextLatinMatch: Int? = null
            var restIdx = runEnd
            while (restIdx < surface.length) {
                val restChar = surface[restIdx]
                if (restChar.isAppleMusicLatinLetter()) {
                    var wordEnd = restIdx + 1
                    while (wordEnd < surface.length && (surface[wordEnd].isAppleMusicLatinLetter() || surface[wordEnd] in "'’-")) {
                        wordEnd++
                    }
                    val latinWord = surface.substring(restIdx, wordEnd).filter { it.isAppleMusicLatinLetter() }.lowercase()
                    if (latinWord.isNotEmpty()) {
                        for (tokI in tIdx until tokens.size) {
                            val normTok = tokens[tokI].filter { it.isAppleMusicLatinLetter() }.lowercase()
                            if (normTok == latinWord) {
                                nextLatinMatch = tokI
                                break
                            }
                        }
                    }
                    break
                }
                restIdx++
            }

            val consumed = if (nextLatinMatch != null) {
                maxOf(1, nextLatinMatch - tIdx)
            } else {
                val remTokens = tokens.size - tIdx
                val remKanji = (runEnd until surface.length).count { surface[it].isKanjiOrHangul() }
                if (remKanji > 0) {
                    maxOf(1, minOf(runLength, remTokens - remKanji))
                } else {
                    remTokens
                }
            }

            val tokEnd = minOf(tokens.size, tIdx + consumed)
            val assignedTokens = tokens.subList(tIdx, tokEnd)
            tIdx = tokEnd

            if (assignedTokens.size == runLength) {
                assignedTokens.forEachIndexed { i, tok ->
                    rubyByWord[charToWord[sIdx + i]].add(tok)
                }
            } else if (assignedTokens.size == 1) {
                rubyByWord[charToWord[sIdx]].add(assignedTokens[0])
            } else {
                for (i in 0 until minOf(runLength, assignedTokens.size)) {
                    val tok = if (i == runLength - 1 && assignedTokens.size > runLength) {
                        assignedTokens.subList(i, assignedTokens.size).joinToString(" ")
                    } else {
                        assignedTokens[i]
                    }
                    rubyByWord[charToWord[sIdx + i]].add(tok)
                }
            }
            sIdx = runEnd
        } else if (character.isAppleMusicLatinLetter()) {
            var wordEnd = sIdx + 1
            while (wordEnd < surface.length && (surface[wordEnd].isAppleMusicLatinLetter() || surface[wordEnd] in "'’-")) {
                wordEnd++
            }
            val latinWord = surface.substring(sIdx, wordEnd).filter { it.isAppleMusicLatinLetter() }.lowercase()
            if (tIdx < tokens.size) {
                val normTok = tokens[tIdx].filter { it.isAppleMusicLatinLetter() }.lowercase()
                if (normTok == latinWord) {
                    tIdx++
                }
            }
            sIdx = wordEnd
        } else {
            if (tIdx < tokens.size && tokens[tIdx] == character.toString()) {
                tIdx++
            }
            sIdx++
        }
    }

    return rubyByWord.map { it.joinToString(" ") }
}

internal fun attachRubyByCorrespondence(words: List<LyricWord>, reading: String): List<String> {
    if (words.isEmpty()) return emptyList()
    val cleanReading = reading.trim()
    if (cleanReading.isBlank()) return List(words.size) { "" }

    if (cleanReading.contains(' ') || cleanReading.any { it.isAppleMusicLatinLetter() }) {
        val syllableAligned = attachRubyBySyllables(words, cleanReading)
        if (syllableAligned.any { it.isNotBlank() }) {
            return syllableAligned
        }
    }

    val readingChars = cleanReading.filterNot { it.isWhitespace() }.toList()
    if (readingChars.isEmpty()) return List(words.size) { "" }

    val charToWord = mutableListOf<Int>()
    val surface = buildString {
        words.forEachIndexed { index, word ->
            word.text.forEach { character ->
                append(character)
                charToWord += index
            }
        }
    }
    val rubyByWord = MutableList(words.size) { StringBuilder() }
    var surfaceIndex = 0
    var readingIndex = 0
    while (surfaceIndex < surface.length) {
        val character = surface[surfaceIndex]
        when {
            character.isWhitespace() -> surfaceIndex++
            character.isAppleMusicCjkIdeograph() -> {
                var runEnd = surfaceIndex + 1
                while (runEnd < surface.length && surface[runEnd].isAppleMusicCjkIdeograph()) {
                    runEnd++
                }
                val consumed = readingConsumedForKanjiRun(
                    rest = surface.substring(runEnd),
                    reading = readingChars,
                    readingIndex = readingIndex
                )
                val rubyEnd = (readingIndex + consumed).coerceAtMost(readingChars.size)
                val runLength = runEnd - surfaceIndex
                val pieces = splitReadingAcrossKanji(
                    reading = readingChars.subList(readingIndex, rubyEnd),
                    kanjiCount = runLength
                )
                pieces.forEachIndexed { offset, piece ->
                    if (piece.isNotEmpty()) {
                        rubyByWord[charToWord[surfaceIndex + offset]].append(piece)
                    }
                }
                readingIndex = rubyEnd
                surfaceIndex = runEnd
            }
            character.isAppleMusicKana() || character.isAppleMusicLatinLetter() || character.isDigit() -> {
                if (readingIndex < readingChars.size && kanaEquals(character, readingChars[readingIndex])) {
                    readingIndex++
                }
                surfaceIndex++
            }
            else -> {
                if (readingIndex < readingChars.size && character == readingChars[readingIndex]) {
                    readingIndex++
                }
                surfaceIndex++
            }
        }
    }
    if (readingIndex < readingChars.size) {
        val leftover = readingChars.subList(readingIndex, readingChars.size).joinToString("")
        val target = rubyByWord.indices.lastOrNull { rubyByWord[it].isNotEmpty() }
            ?: words.indexOfLast { word -> word.text.any { it.isAppleMusicCjkIdeograph() } }
                .takeIf { it >= 0 }
            ?: 0
        rubyByWord[target].append(leftover)
    }
    return rubyByWord.map { it.toString() }
}

private fun readingConsumedForKanjiRun(
    rest: String,
    reading: List<Char>,
    readingIndex: Int
): Int {
    val remaining = reading.size - readingIndex
    if (remaining <= 0) return 0
    val laterKanjiRuns = countIdeographRuns(rest)
    val nextAnchor = rest.firstOrNull { character ->
        character.isAppleMusicKana() || character.isAppleMusicLatinLetter() || character.isDigit()
    }
    if (nextAnchor == null) {
        return if (laterKanjiRuns > 0) {
            (remaining - laterKanjiRuns).coerceAtLeast(1).coerceAtMost(remaining)
        } else {
            remaining
        }
    }
    val anchorAt = reading.subList(readingIndex, reading.size).indexOfFirst { kanaEquals(it, nextAnchor) }
    if (anchorAt >= 0) return anchorAt
    if (laterKanjiRuns <= 0) return remaining
    val keep = laterKanjiRuns.coerceAtMost(remaining - 1)
    return (remaining - keep).coerceAtLeast(1)
}

private fun countIdeographRuns(text: String): Int {
    var count = 0
    var inRun = false
    text.forEach { character ->
        val ideograph = character.isAppleMusicCjkIdeograph()
        if (ideograph && !inRun) count++
        inRun = ideograph
    }
    return count
}

private fun splitReadingAcrossKanji(reading: List<Char>, kanjiCount: Int): List<String> {
    if (kanjiCount <= 0) return emptyList()
    if (kanjiCount == 1) return listOf(reading.joinToString(""))
    if (reading.isEmpty()) return List(kanjiCount) { "" }
    val pieces = MutableList(kanjiCount) { StringBuilder() }
    val guaranteed = minOf(kanjiCount, reading.size)
    repeat(guaranteed) { index -> pieces[index].append(reading[index]) }
    if (reading.size > guaranteed) {
        pieces[kanjiCount - 1].append(reading.subList(guaranteed, reading.size).joinToString(""))
    }
    return pieces.map { it.toString() }
}

private fun kanaEquals(first: Char, second: Char): Boolean {
    fun fold(character: Char): Char {
        if (character in '\u30A1'..'\u30F6') return (character.code - 0x60).toChar()
        return character
    }
    return fold(first) == fold(second)
}

private fun timedRangesOverlap(first: LyricWord, second: LyricWord): Boolean =
    minOf(first.endMs, second.endMs) > maxOf(first.startMs, second.startMs)

private fun overlapMs(first: LyricWord, second: LyricWord): Long =
    (minOf(first.endMs, second.endMs) - maxOf(first.startMs, second.startMs)).coerceAtLeast(0L)

private fun Char.isAppleMusicCjkIdeograph(): Boolean = isKanjiOrHangul()

private fun AppleMusicRenderWord.sustainGlowAlpha(positionMs: Long, active: Boolean): Float {
    val sustainEndMs = sustainEndMs ?: return 0f
    if (!active || positionMs !in word.startMs until sustainEndMs) return 0f
    val duration = sustainEndMs - word.startMs
    val elapsed = positionMs - word.startMs
    // ConePlayer starts the held-note envelope at the beginning of the marked word; it does not
    // wait for a separate attack delay. This is why its halo is already visible around the first
    // sung glyph in a long "Oh" rather than appearing halfway through the word.
    val progress = (elapsed.toFloat() / duration.coerceAtLeast(1L))
        .coerceIn(0f, 1f)
    return if (progress < 0.7f) {
        sin((progress / 0.7f) * (PI.toFloat() / 2f))
    } else {
        cos(((progress - 0.7f) / 0.3f) * (PI.toFloat() / 2f))
    }.coerceIn(0f, 1f)
}

internal data class AppleMusicRenderWord(
    val word: LyricWord,
    val sustainEndMs: Long? = null,
    val seekStartMs: Long = word.startMs
) {
    val sustainDurationMs: Long get() = (sustainEndMs ?: word.endMs) - word.startMs
}

internal fun List<LyricWord>.toAppleMusicRenderWords(
    lineText: String,
    sustainThresholdMs: Int
): List<AppleMusicRenderWord> = toAppleMusicRenderWords(lineText, sustainThresholdMs, null)

internal fun List<LyricWord>.toAppleMusicRenderWords(
    lineText: String,
    sustainThresholdMs: Int,
    measureAdvance: ((String) -> Double)?
): List<AppleMusicRenderWord> {
    if (isEmpty() || lineText.isBlank()) return emptyList()
    val result = mutableListOf<AppleMusicRenderWord>()
    var cursor = 0
    forEachIndexed { index, word ->
        // TTML credit punctuation often has begin == end. Keep it visible and reveal it
        // at that timestamp instead of silently dropping the colon/slash from the line.
        if (word.text.isBlank() || word.endMs < word.startMs) return@forEachIndexed
        val start = lineText.indexOf(word.text, cursor)
        if (start < 0) return emptyList()
        val end = start + word.text.length
        val nextStart = getOrNull(index + 1)?.text?.let { next -> lineText.indexOf(next, end) } ?: -1
        val suffix = when {
            nextStart > end -> lineText.substring(end, nextStart)
            index == lastIndex && end < lineText.length -> lineText.substring(end)
            else -> ""
        }
        val duration = word.endMs - word.startMs
        val splitForCharacters = word.shouldSplitForAppleMusicCharacters(sustainThresholdMs)
        if (splitForCharacters) {
            val chars = staticLyricLayoutUnits(word.text)
            val weights = chars.map { measureAdvance?.invoke(it) ?: 1.0 }
            val totalWeight = weights.sum().coerceAtLeast(1.0)
            var elapsed = 0.0
            chars.forEachIndexed { charIndex, char ->
                val segmentStart = word.startMs + (duration * elapsed / totalWeight).toLong()
                elapsed += weights[charIndex]
                val segmentEnd = if (charIndex == chars.lastIndex) word.endMs
                    else word.startMs + (duration * elapsed / totalWeight).toLong()
                result += AppleMusicRenderWord(
                    word = LyricWord(char + if (charIndex == chars.lastIndex) suffix else "", segmentStart, segmentEnd),
                    sustainEndMs = word.endMs, seekStartMs = word.startMs
                )
            }
        } else {
            // TTML providers sometimes put a short English phrase in a single timed span.
            // Split it at word boundaries so each word gets its own progressive feather.
            result += AppleMusicRenderWord(
                word = word.copy(text = word.text + suffix),
                sustainEndMs = word.endMs.takeIf { duration >= sustainThresholdMs.coerceAtLeast(0) }
            )
                .splitEnglishPhraseForAppleMusic(measureAdvance)
        }
        cursor = end + suffix.length
    }
    return result
}

/**
 * A TTML/LRC provider may put a whole long CJK phrase in one timed span. If that span wraps in
 * the player, a single BasicText child gives every visual row the same progress. Split long
 * timed phrases into character-sized children so wrapped rows can complete from top to bottom.
 */
internal fun LyricWord.shouldSplitForAppleMusicCharacters(
    sustainThresholdMs: Int = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS
): Boolean {
    if (ruby.isNotEmpty()) return false
    if (endMs - startMs < sustainThresholdMs.coerceAtLeast(0).toLong() || text.length <= 1) return false
    // Latin words should never be split into characters across line wraps.
    // Whole words are kept intact so that "stranger" never breaks into "stra" and "nger".
    if (text.any { it.isAppleMusicLatinLetter() }) return false
    return text.any { it.isAppleMusicCjkCharacter() }
}

private fun Char.isAppleMusicLatinLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

/**
 * Apple word-timed lyrics split English into sung syllables (`heart` / `brea` / `ker`).
 * Those pieces must wrap as one word. A break is allowed only at whitespace or where a
 * Latin word starts, so CJK can still wrap per character.
 */
internal fun lyricUnitBreakAllowedBefore(texts: List<String>): BooleanArray =
    BooleanArray(texts.size) { index ->
        index == 0 || ((!continuesLatinWord(texts[index - 1], texts[index])) &&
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

private fun Char.isAppleMusicCjkCharacter(): Boolean {
    val block = Character.UnicodeBlock.of(this)
    return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A ||
        block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B ||
        block == Character.UnicodeBlock.HIRAGANA ||
        block == Character.UnicodeBlock.KATAKANA ||
        block == Character.UnicodeBlock.HANGUL_SYLLABLES
}

private fun AppleMusicRenderWord.splitEnglishPhraseForAppleMusic(measureAdvance: ((String) -> Double)? = null): List<AppleMusicRenderWord> {
    if (word.ruby.isNotEmpty()) return listOf(this)
    val sourceText = word.text
    if (!sourceText.any { it in 'a'..'z' || it in 'A'..'Z' } || !sourceText.any(Char::isWhitespace)) {
        return listOf(this)
    }
    val segments = Regex("\\S+\\s*").findAll(sourceText).map { it.value }.toList()
    if (segments.size < 2) return listOf(this)

    val weights = segments.map { segment -> measureAdvance?.invoke(segment) ?: segment.count { it.isLetterOrDigit() }.coerceAtLeast(1).toDouble() }
    val totalWeight = weights.sum().coerceAtLeast(1.0)
    val duration = (word.endMs - word.startMs).coerceAtLeast(0L)
    var elapsed = 0.0
    return segments.mapIndexed { index, segment ->
        val startMs = word.startMs + (duration * elapsed / totalWeight).toLong()
        elapsed += weights[index]
        val endMs = if (index == segments.lastIndex) word.endMs
            else word.startMs + (duration * elapsed / totalWeight).toLong()
        AppleMusicRenderWord(LyricWord(segment, startMs, endMs),
            sustainEndMs = sustainEndMs?.takeIf { index == segments.lastIndex }, seekStartMs = seekStartMs)
    }
}

/** Keep inter-word whitespace on the previous unit so a wrapped row starts at the shared edge. */
internal fun List<LyricWord>.moveLeadingSpacesToPreviousWord(): List<LyricWord> {
    val result = mutableListOf<LyricWord>()
    forEach { word ->
        val leadingWhitespace = word.text.takeWhile(Char::isWhitespace)
        if (leadingWhitespace.isNotEmpty() && result.isNotEmpty()) {
            val previous = result.removeAt(result.lastIndex)
            result += previous.copy(text = previous.text + leadingWhitespace)
        }
        val visibleText = word.text.drop(leadingWhitespace.length)
        if (visibleText.isNotEmpty()) result += word.copy(text = visibleText)
    }
    return result
}

/**
 * TTML ruby often arrives as one timed span for a whole Japanese phrase. Split that span into
 * character-sized timed units before attaching ruby text so the reading can sit below its own
 * character instead of becoming one second line under the whole phrase.
 */
internal fun List<LyricWord>.splitForAppleMusicRuby(): List<LyricWord> {
    if (isEmpty()) return this
    return flatMap { word ->
        if (word.ruby.isNotEmpty()) return@flatMap listOf(word)
        val pieces = mutableListOf<StringBuilder>()
        word.text.forEach { character ->
            if (character.isWhitespace() && pieces.isNotEmpty()) {
                pieces.last().append(character)
            } else {
                pieces += StringBuilder().append(character)
            }
        }
        val hasMultipleCjkCharacters = pieces.size > 1 &&
            pieces.any { piece -> piece.any { it.isAppleMusicCjkCharacter() } }
        val duration = word.endMs - word.startMs
        if (!hasMultipleCjkCharacters || duration < pieces.size.toLong()) {
            listOf(word)
        } else {
            pieces.mapIndexed { index, piece ->
                val start = word.startMs + duration * index / pieces.size
                val end = if (index == pieces.lastIndex) {
                    word.endMs
                } else {
                    word.startMs + duration * (index + 1) / pieces.size
                }
                LyricWord(
                    text = piece.toString(),
                    startMs = start,
                    endMs = end.coerceAtLeast(start + 1L)
                )
            }
        }
    }
}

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

/** Flamingo applies the letter wave to held words of 2–10 characters lasting at least one second. */
private fun flamingoWaveEligible(referenceMotion: Boolean, renderWord: AppleMusicRenderWord, letterCount: Int): Boolean =
    referenceMotion && renderWord.sustainEndMs != null &&
        renderWord.sustainDurationMs >= 1000L && letterCount in 2..10

/** smoothstep((duration - 1000) / 2000): longer notes get the fuller 1.12× swell. */
internal fun flamingoWaveStrength(durationMs: Long): Float {
    val t = ((durationMs - 1000L) / 2000f).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Unsung and completed units need one text pass, rather than one full pass per letter. */
internal fun flamingoWaveActiveAt(referenceMotion: Boolean, renderWord: AppleMusicRenderWord, letterCount: Int, positionMs: Long): Boolean =
    flamingoWaveEligible(referenceMotion, renderWord, letterCount) &&
        positionMs > renderWord.word.startMs && positionMs < (renderWord.sustainEndMs ?: renderWord.word.endMs)
