package com.ella.music.ui.poster

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.primaryEndMs
import com.ella.music.ui.player.LocalKaraokeRainbowOverride
import com.ella.music.ui.player.hasMiniLyric
import com.ella.music.ui.player.interludes
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.collectLatest
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.material.isRenderEffectSupported

/**
 * Original stacked-lyric stage in the spirit of theatrical karaoke walls: the active
 * line stays sharp and word-lit at center while neighbours drift away with distance —
 * dimmer, smaller and softly defocused — and the whole column springs after the
 * playback position. Layout, falloff curves and motion are all native; only the
 * shared karaoke renderer is reused.
 */
internal data class PosterFlowTextSizes(
    val basePrimarySp: Float,
    val baseNeighbourSp: Float,
    val baseSecondarySp: Float,
    val secondaryFontScale: Float,
    val backgroundTextSizeSp: Float
)

internal fun resolvePosterFlowTextSizes(
    viewportHeightDp: Float,
    fontScale: Float
): PosterFlowTextSizes {
    val basePrimarySp = viewportHeightDp * 0.096f
    val baseNeighbourSp = viewportHeightDp * 0.045f
    val baseSecondarySp = baseNeighbourSp * 0.72f
    val secondaryFontScale = 0.62f
    return PosterFlowTextSizes(
        basePrimarySp = basePrimarySp,
        baseNeighbourSp = baseNeighbourSp,
        baseSecondarySp = baseSecondarySp,
        secondaryFontScale = secondaryFontScale,
        backgroundTextSizeSp = baseSecondarySp * fontScale * secondaryFontScale
    )
}

/**
 * Single layout text size shared by active and neighbour rows so toggling active state
 * never changes line wrapping or measured row height.
 */
internal fun resolvePosterFlowStablePrimarySp(
    viewportWidthDp: Float,
    textSizes: PosterFlowTextSizes
): Float = minOf(
    viewportWidthDp * 0.105f,
    textSizes.basePrimarySp * 0.72f
).coerceAtLeast(textSizes.baseNeighbourSp * 1.15f)

internal data class PosterFlowRowRect(
    val index: Int,
    val top: Float,
    val bottom: Float,
    val height: Float
)

internal data class PosterFlowScrollBounds(
    val minScrollY: Float,
    val maxScrollY: Float,
    val isTallLine: Boolean
) {
    fun targetAt(lineProgress: Float): Float {
        if (!isTallLine) return minScrollY
        val p = lineProgress.coerceIn(0f, 1f)
        return minScrollY + (maxScrollY - minScrollY) * p
    }
}

private data class PosterFlowScrollRequest(
    val focusIndex: Int,
    val isMeasured: Boolean,
    val bounds: PosterFlowScrollBounds
)

/**
 * Computes stacked row top coordinates in px strictly from measured heights (or [estimatedPx]
 * for rows not yet measured), guaranteeing `top[k] = top[k - 1] + height[k - 1] + gapPx`.
 */
internal fun computePosterFlowRowTops(
    heights: Map<Int, Int>,
    indices: List<Int>,
    gapPx: Float,
    estimatedPx: Float
): Map<Int, Float> {
    if (indices.isEmpty()) return emptyMap()
    val tops = LinkedHashMap<Int, Float>(indices.size)
    var cursor = 0f
    for (index in indices) {
        tops[index] = cursor
        val heightPx = (heights[index]?.toFloat() ?: estimatedPx).coerceAtLeast(0f)
        cursor += heightPx + gapPx
    }
    return tops
}

/**
 * Computes scroll target bounds for the focus row. Normal lines center at 46% of viewport height;
 * tall lines exceeding 78% of viewport height start near the upper margin (14%) and scroll smoothly
 * down until their bottom clears the lower margin (18%).
 */
internal fun computePosterFlowScrollBounds(
    focusTop: Float,
    focusHeight: Float,
    viewportHeightPx: Float
): PosterFlowScrollBounds {
    val safeViewportH = viewportHeightPx.coerceAtLeast(1f)
    if (focusHeight > safeViewportH * 0.78f) {
        val topMargin = safeViewportH * 0.14f
        val bottomMargin = safeViewportH * 0.18f
        val minScrollY = focusTop - topMargin
        val maxScrollY = (focusTop + focusHeight) - (safeViewportH - bottomMargin)
        return PosterFlowScrollBounds(
            minScrollY = minScrollY,
            maxScrollY = maxScrollY.coerceAtLeast(minScrollY),
            isTallLine = true
        )
    }
    val focusCenterY = focusTop + focusHeight * 0.5f
    val targetY = focusCenterY - safeViewportH * 0.46f
    return PosterFlowScrollBounds(
        minScrollY = targetY,
        maxScrollY = targetY,
        isTallLine = false
    )
}

internal fun computePosterFlowScrollTargetY(
    focusTop: Float,
    focusHeight: Float,
    viewportHeightPx: Float,
    lineProgress: Float = 0f
): Float = computePosterFlowScrollBounds(
    focusTop = focusTop,
    focusHeight = focusHeight,
    viewportHeightPx = viewportHeightPx
).targetAt(lineProgress)

internal fun computePosterFlowVisibleRowRects(
    rowTops: Map<Int, Float>,
    heights: Map<Int, Int>,
    visibleIndices: List<Int>,
    scrollY: Float,
    estimatedPx: Float
): List<PosterFlowRowRect> = visibleIndices.mapNotNull { index ->
    val rowTop = rowTops[index] ?: return@mapNotNull null
    val heightPx = (heights[index]?.toFloat() ?: estimatedPx).coerceAtLeast(0f)
    val screenTop = rowTop - scrollY
    PosterFlowRowRect(
        index = index,
        top = screenTop,
        bottom = screenTop + heightPx,
        height = heightPx
    )
}

/**
 * Computes monotonic sung progress in `[0f, 1f]` for [line] at [positionMs], following
 * word-level timing when available and falling back to line elapsed duration otherwise.
 */
internal fun computePosterFlowLineProgress(
    line: LyricLine,
    nextLine: LyricLine?,
    positionMs: Long
): Float {
    if (!line.hasTiming) return 0f
    if (line.parts.isNotEmpty()) {
        var charCursor = 0
        data class TimedSpan(val startChar: Int, val endChar: Int, val startMs: Long, val endMs: Long)
        val timedSpans = ArrayList<TimedSpan>(line.parts.size)
        for (part in line.parts) {
            val partLen = part.text.length
            val startChar = charCursor
            val endChar = charCursor + partLen
            charCursor = endChar
            val s = part.startMs
            val e = part.endMs
            if (s != null && e != null) {
                timedSpans.add(TimedSpan(startChar, endChar, s, e.coerceAtLeast(s)))
            }
        }
        val totalChars = charCursor.coerceAtLeast(1)
        if (timedSpans.isNotEmpty()) {
            if (positionMs <= timedSpans.first().startMs) return 0f
            if (positionMs >= timedSpans.last().endMs) return 1f
            for (i in timedSpans.indices) {
                val cur = timedSpans[i]
                if (positionMs <= cur.endMs) {
                    val dur = (cur.endMs - cur.startMs).coerceAtLeast(1L)
                    val frac = ((positionMs - cur.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    val charPos = cur.startChar + (cur.endChar - cur.startChar) * frac
                    return (charPos / totalChars.toFloat()).coerceIn(0f, 1f)
                }
                if (i + 1 < timedSpans.size) {
                    val next = timedSpans[i + 1]
                    if (positionMs < next.startMs) {
                        val gapDur = (next.startMs - cur.endMs).coerceAtLeast(1L)
                        val gapFrac = ((positionMs - cur.endMs).toFloat() / gapDur.toFloat()).coerceIn(0f, 1f)
                        val charPos = cur.endChar + (next.startChar - cur.endChar) * gapFrac
                        return (charPos / totalChars.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
            return 1f
        }
    }
    val startMs = line.timeMs
    val endMs = line.primaryEndMs(nextLine = nextLine).coerceAtLeast(startMs + 1L)
    return ((positionMs - startMs).toFloat() / (endMs - startMs).toFloat()).coerceIn(0f, 1f)
}

@Composable
internal fun PosterFlowLyrics(
    lyrics: List<LyricLine>, currentIndex: Int, position: State<Long>, time: State<Float>,
    fallbackTitle: String, showTranslation: Boolean, showPronunciation: Boolean,
    fontFamily: FontFamily?, translationFontFamily: FontFamily?, fontWeight: FontWeight,
    fontScale: Float, wordLiftEnabled: Boolean,
    showRuby: Boolean = true,
    pronunciationAligned: Boolean = false,
    pronunciationBelow: Boolean = false,
    fauxWordTimingEnabled: Boolean = false,
    lineEndHoldMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS,
    modifier: Modifier = Modifier
) {
    val interludes = remember(lyrics) { lyrics.interludes() }
    val holdPolicy = remember(interludes, lineEndHoldMs) {
        com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy(
            holdMs = lineEndHoldMs,
            interludes = interludes
        )
    }
    val timeline = remember(lyrics, holdPolicy) {
        com.ella.music.data.lyrics.timeline.LyricTimelines.get(lyrics, holdPolicy = holdPolicy)
    }
    val displayIndex = remember(lyrics, interludes) {
        com.ella.music.ui.player.LyricDisplayIndex.from(lyrics, interludes = interludes)
    }
    val displayState by remember(displayIndex, timeline, position) {
        derivedStateOf {
            com.ella.music.ui.player.LyricDisplayResolver.resolve(
                index = displayIndex,
                timeline = timeline,
                positionMs = position.value
            )
        }
    }
    val frame = displayState.timelineFrame
    val safeIndex = displayState.displayFocusIndex.takeIf { it in lyrics.indices }
        ?: currentIndex.takeIf { it in lyrics.indices }
        ?: lyrics.indexOfFirst { it.hasMiniLyric() }
    CompositionLocalProvider(LocalKaraokeRainbowOverride provides false) {
        BoxWithConstraints(
            modifier.fillMaxSize().clipToBounds().background(Color(0xFF06070C))
                .testTag("lyric-scene-Flow")
        ) {
            PosterFlowBackdrop(time, Modifier.fillMaxSize())
            if (safeIndex < 0) {
                Text(
                    fallbackTitle.ifBlank { stringResource(R.string.player_no_lyrics) },
                    color = Color.White, fontSize = 34.sp, fontFamily = fontFamily,
                    fontWeight = fontWeight, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 32.dp)
                )
                return@BoxWithConstraints
            }
            val density = LocalDensity.current
            val viewportWidth = maxWidth
            val viewportHeightPx = with(density) { maxHeight.toPx() }
            val columnWidth = viewportWidth * 0.80f
            val gapPx = with(density) { 30.dp.toPx() }
            val estimatedPx = with(density) { 58.dp.toPx() }
            val blurAvailable = remember { isRenderEffectSupported() }
            val textSizes = remember(maxHeight.value, fontScale) {
                resolvePosterFlowTextSizes(maxHeight.value, fontScale)
            }
            val stablePrimarySp = remember(viewportWidth.value, textSizes) {
                resolvePosterFlowStablePrimarySp(viewportWidth.value, textSizes)
            }

            // Key measured heights on all layout-affecting parameters so stale heights never leak
            // across songs, orientations, font scales, or companion-track toggles.
            val heights = remember(
                lyrics,
                viewportWidth,
                viewportHeightPx,
                fontScale,
                showTranslation,
                showPronunciation,
                showRuby,
                fontFamily,
                translationFontFamily,
                fontWeight,
                pronunciationAligned,
                pronunciationBelow
            ) {
                mutableStateMapOf<Int, Int>()
            }

            val first = (safeIndex - 7).coerceAtLeast(0)
            val last = (safeIndex + 12).coerceAtMost(lyrics.lastIndex)
            val indices = ((first..last).toSet() + frame.singing + frame.visual)
                .sorted()
                .filter { lyrics.getOrNull(it)?.hasMiniLyric() == true }
            val stackMax = maxOf(last, indices.maxOrNull() ?: last).coerceAtMost(lyrics.lastIndex)
            val stackIndices = remember(lyrics, stackMax, safeIndex) {
                (0..stackMax).filter { it == safeIndex || lyrics.getOrNull(it)?.hasMiniLyric() == true }
            }
            val rowTops by remember(stackIndices, gapPx, estimatedPx) {
                derivedStateOf {
                    computePosterFlowRowTops(
                        heights = heights,
                        indices = stackIndices,
                        gapPx = gapPx,
                        estimatedPx = estimatedPx
                    )
                }
            }

            val scrollY = remember(
                lyrics,
                viewportWidth,
                viewportHeightPx,
                fontScale,
                showTranslation,
                showPronunciation,
                showRuby,
                fontFamily,
                translationFontFamily,
                fontWeight,
                pronunciationAligned,
                pronunciationBelow
            ) {
                Animatable(0f)
            }
            val currentSafeIndex by rememberUpdatedState(safeIndex)

            LaunchedEffect(
                lyrics,
                viewportWidth,
                viewportHeightPx,
                fontScale,
                showTranslation,
                showPronunciation,
                showRuby,
                fontFamily,
                translationFontFamily,
                fontWeight,
                pronunciationAligned,
                pronunciationBelow
            ) {
                var anchored = false
                var anchoredMeasured = false
                var lastFocusIndex = -1

                snapshotFlow {
                    val focusIdx = currentSafeIndex
                    val focusHeight = heights[focusIdx]?.toFloat() ?: estimatedPx
                    val focusTop = rowTops[focusIdx] ?: 0f
                    PosterFlowScrollRequest(
                        focusIndex = focusIdx,
                        isMeasured = focusIdx in heights,
                        bounds = computePosterFlowScrollBounds(
                            focusTop = focusTop,
                            focusHeight = focusHeight,
                            viewportHeightPx = viewportHeightPx
                        )
                    )
                }.collectLatest { req ->
                    val focusLine = lyrics.getOrNull(req.focusIndex)
                    val nextLine = lyrics.getOrNull(req.focusIndex + 1)
                    val initialProgress = if (req.bounds.isTallLine && focusLine != null) {
                        computePosterFlowLineProgress(focusLine, nextLine, position.value)
                    } else {
                        0f
                    }
                    val targetY = req.bounds.targetAt(initialProgress)
                    val isInitialAnchor = !anchored ||
                        (!anchoredMeasured && req.focusIndex == lastFocusIndex && req.isMeasured)
                    val isHugeJump = abs(targetY - scrollY.value) > viewportHeightPx * 3f
                    anchored = true
                    if (req.isMeasured) anchoredMeasured = true
                    lastFocusIndex = req.focusIndex

                    if (isInitialAnchor || isHugeJump) {
                        scrollY.snapTo(targetY)
                    } else {
                        scrollY.animateTo(
                            targetY,
                            spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                        )
                    }

                    if (req.bounds.isTallLine && focusLine != null) {
                        snapshotFlow {
                            computePosterFlowLineProgress(focusLine, nextLine, position.value)
                        }.collect { progress ->
                            val followTarget = req.bounds.targetAt(progress)
                            if (abs(followTarget - scrollY.value) > 24f) {
                                scrollY.animateTo(followTarget, tween(durationMillis = 160))
                            } else {
                                scrollY.snapTo(followTarget)
                            }
                        }
                    }
                }
            }

            // Custom Layout passes maxHeight = Constraints.Infinity so tall wrapped lines measure
            // and report their true natural height without viewport clipping.
            Layout(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = viewportWidth * 0.11f)
                    .width(columnWidth),
                content = {
                    indices.forEach { index ->
                        key(index) {
                            val line = lyrics[index]
                            val distance = abs(index - safeIndex)
                            val past = index < safeIndex
                            val active = index in displayState.illuminatedIndices
                            val targetAlpha = when {
                                active -> 1f
                                past -> (0.40f - 0.055f * distance).coerceAtLeast(0.08f)
                                else -> (0.30f - 0.045f * distance).coerceAtLeast(0.06f)
                            }
                            val targetScale = if (active) {
                                1f
                            } else {
                                (0.86f - 0.04f * (distance - 1).coerceAtLeast(0)).coerceAtLeast(0.72f)
                            }
                            val targetBlurPx = if (blurAvailable && !active && distance > 0) {
                                ((distance - 0.35f) * 4.5f).coerceIn(0f, 16f)
                            } else {
                                0f
                            }
                            val animatedAlpha = animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(durationMillis = 260),
                                label = "posterFlowAlpha"
                            )
                            val animatedScale = animateFloatAsState(
                                targetValue = targetScale,
                                animationSpec = tween(durationMillis = 260),
                                label = "posterFlowScale"
                            )
                            val animatedBlurPx = animateFloatAsState(
                                targetValue = targetBlurPx,
                                animationSpec = tween(durationMillis = 260),
                                label = "posterFlowBlur"
                            )

                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .onSizeChanged { size -> heights[index] = size.height }
                                    .graphicsLayer {
                                        val top = rowTops[index] ?: 0f
                                        translationY = top - scrollY.value
                                        alpha = animatedAlpha.value
                                        scaleX = animatedScale.value
                                        scaleY = animatedScale.value
                                        transformOrigin = TransformOrigin(0f, 0.5f)
                                        val blur = animatedBlurPx.value
                                        renderEffect = if (blurAvailable && blur > 0.5f) {
                                            val radiusPx = blur.dp.toPx()
                                            BlurEffect(radiusPx, radiusPx, TileMode.Decal)
                                        } else {
                                            null
                                        }
                                    }
                            ) {
                                Box(Modifier.fillMaxWidth().testTag("poster-flow-row-$index")) {
                                    com.ella.music.ui.player.AppleMusicLyricLine(
                                        line = line, active = active,
                                        primaryActive = active && !timeline.isBackground(index),
                                        backgroundActive = active && timeline.isBackground(index),
                                        paused = false, distance = 0, userScrolling = true,
                                        nonCurrentLineBlurEnabled = false, inactiveOpacityBase = 1f,
                                        currentPositionMs = Long.MIN_VALUE, currentPositionState = position.takeIf { active },
                                        showTranslation = showTranslation, showPronunciation = showPronunciation, showRuby = showRuby,
                                        pronunciationBelow = pronunciationBelow,
                                        pronunciationAligned = pronunciationAligned,
                                        fauxWordTimingEnabled = fauxWordTimingEnabled,
                                        fontFamily = fontFamily, translationFontFamily = translationFontFamily, fontWeight = fontWeight,
                                        fontScale = fontScale, secondaryFontScale = textSizes.secondaryFontScale,
                                        primaryTextSizeSp = stablePrimarySp,
                                        secondaryTextSizeSp = textSizes.baseSecondarySp, defaultTextAlign = TextAlign.Start,
                                        contentColor = Color.White, wordLiftEnabled = wordLiftEnabled,
                                        sustainThresholdMs = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
                                        reserveExtraLyricSpace = false, singleLine = false,
                                        onClick = {}, onLongClick = {}, onDoubleClick = null, interactive = false,
                                        primaryGlowColor = Color.White.copy(alpha = 0.22f), primaryGlowRadius = 10f,
                                        backgroundTextSizeSp = textSizes.backgroundTextSizeSp,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            ) { measurables, constraints ->
                val rowConstraints = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
                val placeables = measurables.map { it.measure(rowConstraints) }
                val layoutHeight = if (constraints.hasBoundedHeight) {
                    constraints.maxHeight
                } else {
                    placeables.maxOfOrNull { it.height } ?: 0
                }
                layout(constraints.maxWidth, layoutHeight) {
                    placeables.forEach { it.placeRelative(0, 0) }
                }
            }
            // Edge falloff so lines dissolve into the backdrop instead of clipping.
            Canvas(Modifier.fillMaxSize()) {
                val fade = size.height * 0.17f
                drawRect(
                    Brush.verticalGradient(listOf(Color(0xFF06070C), Color.Transparent),
                        startY = 0f, endY = fade),
                    size = androidx.compose.ui.geometry.Size(size.width, fade)
                )
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF06070C)),
                        startY = size.height - fade, endY = size.height),
                    topLeft = Offset(0f, size.height - fade)
                )
            }
        }
    }
}

/** Slow ambient wash behind the stack: two drifting glows and a fine grain field. */
@Composable
private fun PosterFlowBackdrop(time: State<Float>, modifier: Modifier = Modifier) {
    val grain = remember { Random(29).let { r -> List(420) { Offset(r.nextFloat(), r.nextFloat()) } } }
    Canvas(modifier) {
        val phase = time.value
        val first = Offset(
            size.width * (0.30f + sin(phase * 0.11f) * 0.10f),
            size.height * (0.34f + sin(phase * 0.07f) * 0.08f)
        )
        val second = Offset(
            size.width * (0.74f + sin(phase * 0.09f + 2f) * 0.08f),
            size.height * (0.68f + sin(phase * 0.13f + 1f) * 0.07f)
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFF6E7FAE).copy(alpha = 0.16f), Color.Transparent),
                first, size.width * 0.38f
            ),
            size.width * 0.38f, first
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFF4C3F66).copy(alpha = 0.14f), Color.Transparent),
                second, size.width * 0.32f
            ),
            size.width * 0.32f, second
        )
        grain.forEach { point ->
            drawCircle(
                Color.White.copy(alpha = 0.028f),
                0.55.dp.toPx(),
                Offset(point.x * size.width, point.y * size.height)
            )
        }
    }
}
