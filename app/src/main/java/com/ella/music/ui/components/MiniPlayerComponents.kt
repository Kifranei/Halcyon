package com.ella.music.ui.components

import com.ella.music.ui.player.miniMorphAnchor

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.Song
import kotlinx.coroutines.isActive
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MiniPlayerAnimatedText(
    textState: MiniPlayerTextState,
    transitionDirection: Int,
    lyricProgress: Float,
    lyricPositionMs: Long,
    lyricTiming: MiniPlayerLyricTiming?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    primaryFontSize: Int = 14,
    primaryFontWeight: FontWeight = FontWeight.Medium,
    secondaryFontSize: Int = 12
) {
    // PlayerViewModel deliberately samples the controller at a modest cadence.  Keep the
    // high-frequency interpolation local to this tiny canvas instead of invalidating the
    // whole main screen for every animation frame.
    val smoothedPositionMs = rememberSmoothedMiniPlayerLyricPosition(
        sampledPositionMs = lyricPositionMs,
        isPlaying = isPlaying,
        timing = lyricTiming
    )
    Column(modifier = modifier) {
        AnimatedContent(
            targetState = textState,
            transitionSpec = { miniPlayerTextTransition(transitionDirection) },
            contentKey = { it.primaryTransitionKey() },
            label = "MiniPlayerPrimaryText",
            modifier = Modifier.fillMaxWidth()
        ) { state ->
            MiniPlayerTextRow(
                text = state.primary,
                explicit = state.primaryIsExplicit,
                fontSize = primaryFontSize,
                fontWeight = primaryFontWeight,
                color = if (state.showingLyric) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface,
                enabled = state.showingLyric,
                highlightWithProgress = state.showingLyric,
                fallbackProgress = lyricProgress,
                smoothedPositionMs = smoothedPositionMs,
                lyricTiming = lyricTiming,
                wordTiming = if (state.showingLyric) lyricTiming?.words.orEmpty() else emptyList<LyricWord>(),
                alignEnd = state.showingLyric && miniPlayerAlignEnd(lyricTiming?.agent)
            )
        }
        AnimatedContent(
            targetState = textState,
            transitionSpec = {
                when (resolveMiniPlayerSecondaryTransitionStyle(initialState, targetState)) {
                    MiniPlayerSecondaryTransitionStyle.NONE ->
                        EnterTransition.None togetherWith ExitTransition.None using SizeTransform(clip = false)
                    MiniPlayerSecondaryTransitionStyle.CROSSFADE ->
                        fadeIn(tween(200)) togetherWith fadeOut(tween(150)) using SizeTransform(clip = false)
                    MiniPlayerSecondaryTransitionStyle.SLIDE ->
                        miniPlayerTextTransition(transitionDirection)
                }
            },
            contentKey = { it.secondaryTransitionKey() },
            label = "MiniPlayerSecondaryLyric",
            modifier = Modifier.fillMaxWidth()
        ) { state ->
            val hasBackgroundText = state.showingLyric && !lyricTiming?.backgroundText.isNullOrBlank()
            MiniPlayerTextRow(
                text = state.secondary,
                explicit = state.secondaryIsExplicit,
                fontSize = secondaryFontSize,
                fontWeight = FontWeight.Normal,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                enabled = state.scrollSecondary,
                highlightWithProgress = state.scrollSecondary && (state.highlightSecondaryWithProgress || hasBackgroundText),
                fallbackProgress = lyricProgress,
                smoothedPositionMs = smoothedPositionMs,
                lyricTiming = lyricTiming,
                wordTiming = if (state.scrollSecondary && hasBackgroundText) lyricTiming.backgroundWords else emptyList(),
                alignEnd = state.scrollSecondary && state.showingLyric && miniPlayerAlignEnd(lyricTiming?.agent)
            )
        }
    }
}

private fun AnimatedContentTransitionScope<*>.miniPlayerTextTransition(direction: Int): ContentTransform {
    val outOffset = { width: Int -> -direction * width / 3 }
    val inOffset = { width: Int -> direction * width / 3 }
    val enter = slideInHorizontally(
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        initialOffsetX = inOffset
    ) + fadeIn(
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        initialAlpha = 0.15f
    )
    val exit = slideOutHorizontally(
        animationSpec = tween(300, easing = FastOutLinearInEasing),
        targetOffsetX = outOffset
    ) + fadeOut(
        animationSpec = tween(300, easing = FastOutLinearInEasing),
        targetAlpha = 0f
    )
    return enter togetherWith exit using SizeTransform(clip = false)
}

@Composable
private fun MiniPlayerTextRow(
    text: String,
    explicit: Boolean,
    fontSize: Int,
    fontWeight: FontWeight,
    color: Color,
    enabled: Boolean,
    highlightWithProgress: Boolean,
    fallbackProgress: Float,
    smoothedPositionMs: State<Long>,
    lyricTiming: MiniPlayerLyricTiming?,
    wordTiming: List<LyricWord>,
    alignEnd: Boolean = false
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val fontFamily = MiuixTheme.textStyles.main.fontFamily
        val textStyle = remember(fontSize, fontWeight, fontFamily) {
            TextStyle(
                fontSize = fontSize.sp,
                fontWeight = fontWeight,
                fontFamily = fontFamily
            )
        }
        val measuredTextWidth = remember(text, textStyle, textMeasurer, density) {
            with(density) {
                textMeasurer.measure(
                    text = AnnotatedString(text),
                    style = textStyle,
                    maxLines = 1,
                    softWrap = false
                ).size.width.toDp()
            }
        }
        // Avoid reserving the whole row for a short title: the advisory badge belongs right
        // beside its title, while an overflowing title still receives all remaining marquee room.
        val badgeReservation = if (explicit) 20.dp else 0.dp
        val textWidth = measuredTextWidth.coerceAtLeast(1.dp)
            .coerceAtMost((maxWidth - badgeReservation).coerceAtLeast(1.dp))
        Row(
            modifier = Modifier.width(textWidth + badgeReservation)
                .align(if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AutoScrollingMiniText(
                text = text,
                fontSize = fontSize,
                fontWeight = fontWeight,
                color = color,
                enabled = enabled,
                highlightWithProgress = highlightWithProgress,
                fallbackProgress = fallbackProgress,
                smoothedPositionMs = smoothedPositionMs,
                lyricTiming = lyricTiming,
                wordTiming = wordTiming,
                modifier = Modifier.width(textWidth)
            )
            if (explicit) {
                Spacer(modifier = Modifier.width(2.dp))
                ExplicitBadge(contentColor = color, height = 12.dp)
            }
        }
    }
}

@Composable
internal fun MiniPlayerSquareCover(
    coverState: MiniPlayerCoverState,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    shape: Shape = RoundedCornerShape(6.dp)
) {
    val coverModel = coverState.model
    Box(
        modifier = modifier
            .size(size)
            .miniMorphAnchor(artwork = true, radius = 6.dp)
            .clip(shape)
            .background(MiuixTheme.colorScheme.surface),
        contentAlignment = Alignment.Center
    ) {
        if (coverModel != null) {
            SafeCoverImage(
                model = coverModel,
                contentDescription = null,
                modifier = Modifier
                    .size(size)
                    .clip(shape),
                contentScale = ContentScale.Crop,
                sizePx = 128,
                showDefaultPlaceholder = false
            )
        } else if (coverState.showDefaultCover) {
            DefaultAlbumCover(modifier = Modifier.size(size))
        }
    }
}

@Composable
internal fun MiniPlayerCoverProgress(
    coverState: MiniPlayerCoverState,
    isPlaying: Boolean,
    progress: Float,
    coverRotationEnabled: Boolean,
    coverSize: Dp,
    ringSize: Dp,
    modifier: Modifier = Modifier
) {
    val coverModel = coverState.model
    var coverRotation by remember(coverModel) { mutableFloatStateOf(0f) }

    LaunchedEffect(coverModel, isPlaying, coverRotationEnabled) {
        if (!coverRotationEnabled) {
            coverRotation = 0f
            return@LaunchedEffect
        }
        if (!isPlaying) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val elapsedMs = (frameNanos - lastFrameNanos) / 1_000_000f
                    coverRotation = (coverRotation + elapsedMs * 360f / 20_000f) % 360f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(coverSize)
                .miniMorphAnchor(artwork = true, circular = true)
                .graphicsLayer { rotationZ = coverRotation }
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.surface),
            contentAlignment = Alignment.Center
        ) {
            if (coverModel != null) {
                SafeCoverImage(
                    model = coverModel,
                    contentDescription = null,
                    modifier = Modifier
                        .size(coverSize)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop,
                    sizePx = 128,
                    showDefaultPlaceholder = false
                )
            } else if (coverState.showDefaultCover) {
                DefaultAlbumCover(modifier = Modifier.size(coverSize))
            }
        }
        CircularProgressRing(
            progress = progress,
            color = MiuixTheme.colorScheme.primary,
            trackColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            modifier = Modifier.size(ringSize)
        )
    }
}

@Composable
private fun CircularProgressRing(
    progress: Float,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.graphicsLayer { rotationZ = -90f }) {
        val strokeWidth = 2.dp.toPx()
        val inset = strokeWidth / 2f
        val arcSize = size.copy(width = size.width - strokeWidth, height = size.height - strokeWidth)
        drawArc(
            color = trackColor,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}

@Composable
internal fun rememberMiniPlayerCoverModel(
    song: Song,
    albumArtUri: Uri?,
    loadCoverArt: ((Song) -> Bitmap?)?
): MiniPlayerCoverState {
    val coverState = rememberSongArtworkState(
        song = song,
        albumArtUri = albumArtUri,
        loadCoverArt = loadCoverArt,
        usage = ArtworkUsage.MiniPlayer
    )
    return MiniPlayerCoverState(
        model = coverState.model,
        showDefaultCover = coverState.showDefaultCover
    )
}

internal data class MiniPlayerCoverState(
    val model: Any?,
    val showDefaultCover: Boolean
)

internal fun rememberMiniPlayerTextState(
    song: Song,
    lyricText: String?,
    lyricTranslation: String?
): MiniPlayerTextState {
    val songTitle = song.title.toSongTitlePresentation()
    val hasTranslation = !lyricTranslation.isNullOrBlank()
    return MiniPlayerTextState(
        songId = song.id,
        primary = lyricText ?: songTitle.text,
        secondary = when {
            lyricText != null && hasTranslation -> lyricTranslation.orEmpty()
            lyricText != null -> "${songTitle.text} - ${song.artist}"
            else -> song.artist
        },
        showingLyric = lyricText != null,
        scrollSecondary = lyricText != null && hasTranslation,
        highlightSecondaryWithProgress = false,
        primaryIsExplicit = lyricText == null && songTitle.isExplicit,
        secondaryIsExplicit = lyricText != null && !hasTranslation && songTitle.isExplicit
    )
}

@Composable
private fun AutoScrollingMiniText(
    text: String,
    fontSize: Int,
    fontWeight: FontWeight,
    color: Color,
    enabled: Boolean,
    highlightWithProgress: Boolean,
    fallbackProgress: Float,
    smoothedPositionMs: State<Long>,
    lyricTiming: MiniPlayerLyricTiming?,
    wordTiming: List<LyricWord>,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val highlightedColor = MiuixTheme.colorScheme.onSurface
    var autoScrollElapsedMs by remember(text, enabled) { mutableFloatStateOf(0f) }

    LaunchedEffect(text, enabled) {
        autoScrollElapsedMs = 0f
        if (!enabled) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    autoScrollElapsedMs += (frameNanos - lastFrameNanos) / 1_000_000f
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val fontFamily = MiuixTheme.textStyles.main.fontFamily
    val textStyle = remember(fontSize, fontWeight, fontFamily) {
        TextStyle(
            fontSize = fontSize.sp,
            fontWeight = fontWeight,
            fontFamily = fontFamily
        )
    }
    val textLayout = remember(text, textStyle, textMeasurer) {
        textMeasurer.measure(
            text = AnnotatedString(text),
            style = textStyle,
            maxLines = 1,
            softWrap = false
        )
    }
    val canvasHeight = with(density) { textLayout.size.height.toDp() }
    val wordRanges = remember(text, wordTiming) {
        miniPlayerWordCharacterRanges(text, wordTiming)
    }
    val wordBounds = remember(textLayout, wordRanges) {
        val lefts = FloatArray(wordRanges.size)
        val rights = FloatArray(wordRanges.size)
        wordRanges.forEachIndexed { index, range ->
            val start = range.first
            val endExclusive = range.last + 1
            if (endExclusive > start && endExclusive <= text.length) {
                val firstBox = textLayout.getBoundingBox(start)
                val lastBox = textLayout.getBoundingBox(endExclusive - 1)
                lefts[index] = minOf(firstBox.left, lastBox.left)
                rights[index] = maxOf(firstBox.right, lastBox.right)
            }
        }
        lefts to rights
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(canvasHeight)
            .clipToBounds()
    ) {
        val viewportPx = size.width.toInt().coerceAtLeast(1)
        val textWidth = textLayout.size.width.toFloat()
        val smoothPositionMs = smoothedPositionMs.value
        val timingProgress = lyricTiming?.progressAt(smoothPositionMs)
        // Only real per-word timing drives the karaoke sweep; a line-level lyric stays plain
        // instead of faking a word-by-word highlight out of the whole-line duration.
        val isRtl = text.isRtlMiniLyricText()
        val hasWordTiming = wordTiming.isNotEmpty() && lyricTiming != null
        val sweepState = if (highlightWithProgress && hasWordTiming) {
            miniPlayerWordSweepState(
                words = wordTiming,
                wordLefts = wordBounds.first,
                wordRights = wordBounds.second,
                textWidth = textWidth,
                positionMs = smoothPositionMs,
                fallbackProgress = timingProgress,
                isRtl = isRtl
            )
        } else {
            val fallback = (timingProgress ?: fallbackProgress).coerceIn(0f, 1f)
            MiniPlayerWordSweepState(
                marqueeProgress = fallback,
                highlightedRightPx = textWidth * fallback,
                activeWordIndex = null,
                activeWordLeftPx = 0f,
                inGap = false,
                allComplete = fallback >= 0.995f,
                highlightedLeftPx = textWidth * (1f - fallback),
                activeWordRightPx = textWidth
            )
        }
        val overflowPx = (textWidth - size.width).coerceAtLeast(0f)
        val scrollProgress = if (enabled && overflowPx > 0f) {
            if (hasWordTiming) {
                miniMarqueeProgress(
                    progress = sweepState.marqueeProgress,
                    overflowPx = overflowPx,
                    viewportPx = viewportPx,
                    autoScrollElapsedMs = autoScrollElapsedMs
                )
            } else {
                // Line-level lyrics scroll like a plain marquee: bounce back and forth over
                // the overflow instead of tracking the (unseen) whole-line progress.
                miniPingPongMarqueeProgress(
                    autoScrollElapsedMs = autoScrollElapsedMs,
                    overflowPx = overflowPx,
                    viewportPx = viewportPx
                )
            }
        } else {
            0f
        }
        val offsetPx = if (isRtl) overflowPx * (1f - scrollProgress) else overflowPx * scrollProgress
        val topLeft = Offset(-offsetPx, 0f)

        drawText(
            textLayoutResult = textLayout,
            color = color,
            topLeft = topLeft
        )
        if (hasWordTiming && enabled && highlightWithProgress) {
            if (isRtl) {
                val highlightLeft = (sweepState.highlightedLeftPx - offsetPx)
                    .coerceIn(0f, size.width)
                if (highlightLeft < size.width) {
                    val featherWidth = if (sweepState.allComplete || sweepState.inGap || sweepState.activeWordIndex == null) {
                        0f
                    } else {
                        val activeWordFilledPx = (sweepState.activeWordRightPx - sweepState.highlightedLeftPx)
                            .coerceAtLeast(0f)
                        with(density) { 18.dp.toPx() }
                            .coerceAtMost(activeWordFilledPx)
                            .coerceAtMost(size.width - highlightLeft)
                    }
                    val solidHighlightLeft = (highlightLeft + featherWidth).coerceAtMost(size.width)
                    if (solidHighlightLeft < size.width) {
                        clipRect(
                            left = solidHighlightLeft,
                            top = 0f,
                            right = size.width,
                            bottom = size.height
                        ) {
                            drawText(
                                textLayoutResult = textLayout,
                                color = highlightedColor,
                                topLeft = topLeft
                            )
                        }
                    }
                    if (featherWidth > 0f) {
                        clipRect(
                            left = highlightLeft,
                            top = 0f,
                            right = solidHighlightLeft,
                            bottom = size.height
                        ) {
                            drawText(
                                textLayoutResult = textLayout,
                                brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0f to Color.Transparent,
                                        1f to highlightedColor
                                    ),
                                    // drawText translates its brush with topLeft; clips use viewport coordinates.
                                    startX = highlightLeft + offsetPx,
                                    endX = solidHighlightLeft + offsetPx
                                ),
                                topLeft = topLeft
                            )
                        }
                    }
                }
            } else {
                val highlightRight = (sweepState.highlightedRightPx - offsetPx)
                    .coerceIn(0f, size.width)
                if (highlightRight > 0f) {
                    // Keep completed words crisp during inter-word gaps and at line end; apply the
                    // horizontal feather only inside the currently sweeping word so it never bleeds
                    // into the next unsung word or dims a finished word during a pause.
                    val featherWidth = if (sweepState.allComplete || sweepState.inGap || sweepState.activeWordIndex == null) {
                        0f
                    } else {
                        val activeWordFilledPx = (sweepState.highlightedRightPx - sweepState.activeWordLeftPx)
                            .coerceAtLeast(0f)
                        with(density) { 18.dp.toPx() }
                            .coerceAtMost(activeWordFilledPx)
                            .coerceAtMost(highlightRight)
                    }
                    val solidHighlightRight = (highlightRight - featherWidth).coerceAtLeast(0f)
                    if (solidHighlightRight > 0f) {
                        clipRect(
                            left = 0f,
                            top = 0f,
                            right = solidHighlightRight,
                            bottom = size.height
                        ) {
                            drawText(
                                textLayoutResult = textLayout,
                                color = highlightedColor,
                                topLeft = topLeft
                            )
                        }
                    }
                    if (featherWidth > 0f) {
                        clipRect(
                            left = solidHighlightRight,
                            top = 0f,
                            right = highlightRight,
                            bottom = size.height
                        ) {
                            drawText(
                                textLayoutResult = textLayout,
                                brush = Brush.horizontalGradient(
                                    colorStops = arrayOf(
                                        0f to highlightedColor,
                                        1f to Color.Transparent
                                    ),
                                    startX = solidHighlightRight + offsetPx,
                                    endX = highlightRight + offsetPx
                                ),
                                topLeft = topLeft
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Timing data for a displayed mini-player lyric line. */
data class MiniPlayerLyricTiming(
    val lineStartMs: Long,
    val lineEndMs: Long,
    val words: List<LyricWord>,
    val agent: String? = null,
    val backgroundWords: List<LyricWord> = emptyList(),
    val backgroundText: String? = null
) {
    fun progressAt(positionMs: Long): Float {
        val effectiveEnd = maxOf(lineEndMs, words.maxOfOrNull { it.endMs } ?: lineEndMs)
        return ((positionMs - lineStartMs).toFloat() /
            (effectiveEnd - lineStartMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    }
}

@Composable
private fun rememberSmoothedMiniPlayerLyricPosition(
    sampledPositionMs: Long,
    isPlaying: Boolean,
    timing: MiniPlayerLyricTiming?
): State<Long> {
    return com.ella.music.ui.player.rememberLyricFramePosition(
        sampledPositionMs, isPlaying, active = timing != null)

}

/**
 * Converts word timing to the same horizontal extent that the mini player draws.  This avoids
 * treating a short word and a long word as equal-width chunks, which was the visible source of
 * the old step-like karaoke sweep.
 */
internal data class MiniPlayerWordSweepState(
    val marqueeProgress: Float,
    val highlightedRightPx: Float,
    val activeWordIndex: Int?,
    val activeWordLeftPx: Float,
    val inGap: Boolean,
    val allComplete: Boolean,
    val highlightedLeftPx: Float = 0f,
    val activeWordRightPx: Float = 0f
)

private fun String.isRtlMiniLyricText(): Boolean {
    for (ch in this) {
        when (Character.getDirectionality(ch)) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT,
            Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
    }
    return false
}

/**
 * Separates marquee scroll progress from per-word karaoke fill bounds.
 * During inter-word pauses (`inGap == true`), the fill edge stays anchored at the exact
 * boundary of the last completed word without bleeding into the next unsung word.
 * Supports both LTR (left-to-right) and RTL (right-to-left) word layouts.
 */
internal fun miniPlayerWordSweepState(
    words: List<LyricWord>,
    wordLefts: FloatArray,
    wordRights: FloatArray,
    textWidth: Float,
    positionMs: Long,
    fallbackProgress: Float? = null,
    isRtl: Boolean = false
): MiniPlayerWordSweepState {
    val safeWidth = textWidth.coerceAtLeast(1f)
    if (words.isEmpty() || wordLefts.isEmpty() || wordRights.isEmpty()) {
        val fallback = (fallbackProgress ?: 0f).coerceIn(0f, 1f)
        return MiniPlayerWordSweepState(
            marqueeProgress = fallback,
            highlightedRightPx = safeWidth * fallback,
            activeWordIndex = null,
            activeWordLeftPx = 0f,
            inGap = false,
            allComplete = fallback >= 0.995f,
            highlightedLeftPx = safeWidth * (1f - fallback),
            activeWordRightPx = safeWidth
        )
    }

    val lastWordEndMs = words.maxOfOrNull { it.endMs } ?: 0L
    if (positionMs >= lastWordEndMs) {
        val maxRight = wordRights.maxOrNull()?.coerceAtLeast(textWidth) ?: textWidth
        return MiniPlayerWordSweepState(
            marqueeProgress = 1f,
            highlightedRightPx = maxRight,
            activeWordIndex = null,
            activeWordLeftPx = 0f,
            inGap = false,
            allComplete = true,
            highlightedLeftPx = 0f,
            activeWordRightPx = maxRight
        )
    }

    val count = minOf(words.size, wordLefts.size, wordRights.size)
    if (isRtl) {
        var highlightedLeft = safeWidth
        var activeIndex: Int? = null
        var activeLeft = 0f
        var activeRight = safeWidth
        for (index in 0 until count) {
            val word = words[index]
            val wordLeft = minOf(wordLefts[index], wordRights[index])
            val wordRight = maxOf(wordLefts[index], wordRights[index])
            if (wordRight <= wordLeft) continue
            when {
                positionMs >= word.endMs -> {
                    highlightedLeft = minOf(highlightedLeft, wordLeft)
                }
                positionMs > word.startMs -> {
                    val fraction = ((positionMs - word.startMs).toFloat() /
                        (word.endMs - word.startMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                    val edge = wordRight - (wordRight - wordLeft) * fraction
                    if (edge <= highlightedLeft) {
                        highlightedLeft = edge
                        activeIndex = index
                        activeLeft = wordLeft
                        activeRight = wordRight
                    }
                }
            }
        }
        val progress = ((safeWidth - highlightedLeft) / safeWidth).coerceIn(0f, 1f)
        return MiniPlayerWordSweepState(
            marqueeProgress = progress,
            highlightedRightPx = safeWidth - highlightedLeft,
            activeWordIndex = activeIndex,
            activeWordLeftPx = activeLeft,
            inGap = activeIndex == null && highlightedLeft < safeWidth,
            allComplete = false,
            highlightedLeftPx = highlightedLeft,
            activeWordRightPx = activeRight
        )
    }

    var highlightedRight = 0f
    var activeIndex: Int? = null
    var activeLeft = 0f
    for (index in 0 until count) {
        val word = words[index]
        val wordLeft = minOf(wordLefts[index], wordRights[index])
        val wordRight = maxOf(wordLefts[index], wordRights[index])
        if (wordRight <= wordLeft) continue
        when {
            positionMs >= word.endMs -> {
                highlightedRight = maxOf(highlightedRight, wordRight)
            }
            positionMs > word.startMs -> {
                val fraction = ((positionMs - word.startMs).toFloat() /
                    (word.endMs - word.startMs).coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                val edge = wordLeft + (wordRight - wordLeft) * fraction
                if (edge >= highlightedRight) {
                    highlightedRight = edge
                    activeIndex = index
                    activeLeft = wordLeft
                }
            }
        }
    }

    val progress = (highlightedRight / safeWidth).coerceIn(0f, 1f)
    return MiniPlayerWordSweepState(
        marqueeProgress = progress,
        highlightedRightPx = highlightedRight,
        activeWordIndex = activeIndex,
        activeWordLeftPx = activeLeft,
        inGap = activeIndex == null && highlightedRight > 0f,
        allComplete = false,
        highlightedLeftPx = 0f,
        activeWordRightPx = highlightedRight
    )
}

/**
 * Match TTML/ELRC words to the exact text rendered by the mini player. Some sources differ only
 * in whitespace, punctuation, Unicode apostrophes, or a cleaned display string. Preserve the
 * timed word path in all of those cases instead of falling back to a whole-line sweep.
 */
internal fun miniPlayerWordCharacterRanges(text: String, words: List<LyricWord>): List<IntRange> {
    if (text.isEmpty() || words.isEmpty()) return emptyList()

    var cursor = 0
    return words.mapIndexed { index, word ->
        val match = word.text.takeIf { it.isNotEmpty() }
            ?.let { text.indexOf(it, startIndex = cursor) }
            ?.takeIf { it >= 0 }
            ?.let { start -> MiniPlayerWordMatch(start, start + word.text.length) }
            ?: findNormalizedWordMatch(text, word.text, cursor)
        val remainingWords = (words.size - index).coerceAtLeast(1)
        val start = (match?.start ?: cursor).coerceIn(0, text.length)
        val endExclusive = if (match != null) {
            match.endExclusive.coerceIn(start, text.length)
        } else {
            // A malformed word token must not demote the entire line to linear highlighting.
            // Split the remaining displayed characters in source order as a stable fallback.
            (start + ((text.length - start).toFloat() / remainingWords).toInt().coerceAtLeast(1))
                .coerceAtMost(text.length)
        }
        cursor = endExclusive
        start until endExclusive
    }
}

private data class MiniPlayerWordMatch(val start: Int, val endExclusive: Int)

private fun findNormalizedWordMatch(text: String, word: String, cursor: Int): MiniPlayerWordMatch? {
    val normalizedWord = word.normalizedMiniLyricToken()
    if (normalizedWord.isEmpty()) return null

    val compactText = StringBuilder()
    val originalIndexes = mutableListOf<Int>()
    for (index in cursor.coerceAtLeast(0) until text.length) {
        val character = text[index]
        if (character.isLetterOrDigit()) {
            compactText.append(character.lowercaseChar())
            originalIndexes += index
        }
    }
    val compactStart = compactText.indexOf(normalizedWord)
    if (compactStart < 0) return null
    val compactEnd = compactStart + normalizedWord.length
    return MiniPlayerWordMatch(
        start = originalIndexes[compactStart],
        endExclusive = originalIndexes[compactEnd - 1] + 1
    )
}

private fun String.normalizedMiniLyricToken(): String = buildString {
    this@normalizedMiniLyricToken.forEach { character ->
        if (character.isLetterOrDigit()) append(character.lowercaseChar())
    }
}

private fun miniMarqueeProgress(
    progress: Float,
    overflowPx: Float,
    viewportPx: Int,
    autoScrollElapsedMs: Float
): Float {
    val overflowRatio = overflowPx / viewportPx.coerceAtLeast(1).toFloat()
    val startAt = 0.04f
    val endAt = when {
        overflowRatio >= 1.1f -> 0.76f
        overflowRatio >= 0.55f -> 0.82f
        else -> 0.9f
    }
    val lyricDrivenProgress = ((progress - startAt) / (endAt - startAt)).coerceIn(0f, 1f)
    val autoDelayMs = 420f
    val autoScrollSpeedPxPerSecond = (viewportPx * 0.12f).coerceIn(22f, 42f)
    val autoDrivenProgress = (
        ((autoScrollElapsedMs - autoDelayMs).coerceAtLeast(0f) / 1000f) *
            autoScrollSpeedPxPerSecond /
            overflowPx.coerceAtLeast(1f)
        ).coerceIn(0f, 1f)
    return maxOf(lyricDrivenProgress, autoDrivenProgress)
}

/**
 * Time-driven back-and-forth marquee for lyrics without per-word timing: hold at the start,
 * scroll to the end, hold, then scroll back. The offset is continuous and never jumps.
 */
private fun miniPingPongMarqueeProgress(
    autoScrollElapsedMs: Float,
    overflowPx: Float,
    viewportPx: Int
): Float {
    val speedPxPerSecond = (viewportPx * 0.12f).coerceIn(22f, 42f)
    val travelMs = overflowPx / speedPxPerSecond * 1000f
    if (travelMs <= 0f) return 0f
    val holdMs = 800f
    val period = (travelMs + holdMs) * 2f
    val t = autoScrollElapsedMs % period
    return when {
        t < holdMs -> 0f
        t < holdMs + travelMs -> (t - holdMs) / travelMs
        t < holdMs * 2f + travelMs -> 1f
        else -> 1f - (t - holdMs * 2f - travelMs) / travelMs
    }.coerceIn(0f, 1f)
}

internal data class MiniPlayerPrimaryTransitionKey(
    val songId: Long,
    val primary: String,
    val showingLyric: Boolean,
    val primaryIsExplicit: Boolean
)

internal fun MiniPlayerTextState.primaryTransitionKey(): MiniPlayerPrimaryTransitionKey =
    MiniPlayerPrimaryTransitionKey(
        songId = songId,
        primary = primary,
        showingLyric = showingLyric,
        primaryIsExplicit = primaryIsExplicit
    )

internal data class MiniPlayerSecondaryTransitionKey(
    val songId: Long,
    val secondary: String,
    val scrollSecondary: Boolean,
    val secondaryIsExplicit: Boolean
)

internal fun MiniPlayerTextState.secondaryTransitionKey(): MiniPlayerSecondaryTransitionKey =
    MiniPlayerSecondaryTransitionKey(
        songId = songId,
        secondary = secondary,
        scrollSecondary = scrollSecondary,
        secondaryIsExplicit = secondaryIsExplicit
    )

internal enum class MiniPlayerSecondaryTransitionStyle {
    NONE,
    CROSSFADE,
    SLIDE
}

internal fun resolveMiniPlayerSecondaryTransitionStyle(
    previous: MiniPlayerTextState,
    target: MiniPlayerTextState
): MiniPlayerSecondaryTransitionStyle = when {
    !previous.scrollSecondary &&
        !target.scrollSecondary &&
        previous.songId == target.songId &&
        previous.secondary == target.secondary -> MiniPlayerSecondaryTransitionStyle.NONE
    previous.songId == target.songId &&
        previous.primary == target.primary &&
        previous.showingLyric == target.showingLyric -> MiniPlayerSecondaryTransitionStyle.CROSSFADE
    else -> MiniPlayerSecondaryTransitionStyle.SLIDE
}

internal data class MiniPlayerTextState(
    val songId: Long,
    val primary: String,
    val secondary: String,
    val showingLyric: Boolean,
    val scrollSecondary: Boolean,
    val highlightSecondaryWithProgress: Boolean,
    val primaryIsExplicit: Boolean,
    val secondaryIsExplicit: Boolean
)

@Composable
internal fun PlayerQueueListIcon(
    color: Color,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    Icon(
        painter = painterResource(R.drawable.ic_playlist),
        contentDescription = contentDescription,
        tint = color,
        modifier = modifier
    )
}
