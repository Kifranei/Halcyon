package com.ella.music.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.State
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.display.PronunciationPlacement
import com.ella.music.data.lyrics.display.resolvePronunciationPlacement
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.toDisplayWords
import com.ella.music.data.model.toPronunciationWords
import com.ella.music.data.parser.needsPhoneticAnnotation
import com.ella.music.data.parser.isRtlText
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Gap between the original lyric and stacked romanization / translation. */
internal val AppleMusicLyricSecondaryRowSpacing = 5.dp

internal fun appleMusicLyricStackedSecondaryPadding(aboveOriginal: Boolean) =
    if (aboveOriginal) {
        PaddingValues(bottom = AppleMusicLyricSecondaryRowSpacing)
    } else {
        PaddingValues(top = AppleMusicLyricSecondaryRowSpacing)
    }

/** Shared single-line surface used by the system desktop-lyrics overlay. */
@Composable
internal fun AppleMusicSingleLyricLine(
    line: LyricLine,
    currentPositionMs: Long,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily? = fontFamily,
    fontWeight: FontWeight,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    fontPaddingForTallGlyphs: Boolean = false,
    lyricTextAlign: Int,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    sustainGlowScale: Float = 1f,
    wordLiftScale: Float = 1f,
    singleLine: Boolean,
    inlineStaticSecondaryText: String = "",
    inlineStaticSecondaryWords: List<LyricWord> = emptyList(),
    mergeInlineSecondary: Boolean = false,
    statusBarMarquee: Boolean = false,
    followWordFocus: Boolean = false,
    /** Duration-synced horizontal scroll for overflowing floating desktop lines (#727). */
    lineProgressScroll: Boolean = false,
    /** Word-synced horizontal scroll for overflowing floating desktop lines (#815 ⑥-②). */
    wordFocusScroll: Boolean = false,
    /**
     * Reserve an empty secondary slot when this line lacks pronunciation/translation but other
     * lines in the same lyric set have them, so the primary row never shifts vertically (#727).
     */
    reservePronunciationRow: Boolean = false,
    reserveTranslationRow: Boolean = false,
    /** Desktop overlay override for the unsung-word dim alpha; null follows the shared setting. */
    unsungAlpha: Float? = null,
    /** Force the pronunciation row above the original regardless of the shared below-setting. */
    forcePronunciationAbove: Boolean = false,
    secondaryAlpha: Float = 0.74f,
    interactive: Boolean = true,
    showBackgroundText: Boolean = true,
    primaryOutlineColor: Color? = null,
    primaryOutlineWidth: Float = 0f,
    primaryGlowColor: Color? = null,
    primaryGlowRadius: Float = 0f,
    currentPositionState: State<Long>? = null,
    companionBackground: LyricLine? = null,
    fauxWordTimingOverride: Boolean? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsManager.getInstance(context) }
    val resident = LocalAppleMusicLyricsViewPreferences.current
    val pronunciationBelowSetting by remember(settings) { settings.lyricPronunciationBelow }
        .collectAsState(initial = resident?.pronunciationBelow ?: false)
    val pronunciationBelow = pronunciationBelowSetting && !forcePronunciationAbove
    val sustainThresholdMs by remember(settings) { settings.appleMusicLyricsSustainThresholdMs }
        .collectAsState(initial = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS)
    val pronunciationAligned by remember(settings) { settings.lyricPronunciationWordAligned }
        .collectAsState(initial = resident?.pronunciationWordAligned ?: false)
    val storedFauxWordTimingEnabled by remember(settings) { settings.playerLyricFauxWordTiming }
        .collectAsState(initial = resident?.fauxWordTiming ?: false)
    val fauxWordTimingEnabled = fauxWordTimingOverride ?: storedFauxWordTimingEnabled
    val backgroundTextSizeSp = rememberResolvedBackgroundTextSizeSp(
        fontScale = fontScale,
        fallbackSecondarySp = secondaryTextSizeSp * secondaryFontScale
    )
    val visualStyle = rememberLyricVisualStylePreferences()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val layoutProfile = resolvePlayerLyricLayoutProfile(
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
        smallestScreenWidthDp = configuration.smallestScreenWidthDp
    )
    val renderStyle = remember(
        layoutProfile, primaryTextSizeSp, backgroundTextSizeSp, secondaryTextSizeSp,
        fontScale, secondaryFontScale, pronunciationAligned, pronunciationBelow,
        fauxWordTimingEnabled, showRuby, showPronunciation, showTranslation,
        wordLiftEnabled, sustainThresholdMs, unsungAlpha, visualStyle
    ) {
        LyricRenderStyle(
            layoutProfile = layoutProfile,
            primarySizeSp = primaryTextSizeSp,
            backgroundSizeSp = backgroundTextSizeSp,
            secondarySizeSp = secondaryTextSizeSp,
            fontScale = fontScale,
            secondaryFontScale = secondaryFontScale,
            pronunciationAligned = pronunciationAligned,
            pronunciationBelow = pronunciationBelow,
            fauxWordTimingEnabled = fauxWordTimingEnabled,
            showRuby = showRuby,
            showPronunciation = showPronunciation,
            showTranslation = showTranslation,
            wordLiftEnabled = wordLiftEnabled,
            sustainThresholdMs = sustainThresholdMs,
            unsungWordAlpha = unsungAlpha,
            rainbowEnabled = visualStyle.rainbowEnabled,
            hdrHighlightEnabled = visualStyle.hdrHighlightEnabled,
            sharedUnsungOpacity = visualStyle.sharedUnsungOpacity
        )
    }
    val defaultTextAlign = when (lyricTextAlign) {
        SettingsManager.PLAYER_LYRIC_ALIGN_CENTER -> TextAlign.Center
        SettingsManager.PLAYER_LYRIC_ALIGN_RIGHT -> TextAlign.End
        else -> TextAlign.Start
    }
    AppleMusicLyricLine(
        renderStyle = renderStyle,
        backgroundTextSizeSp = backgroundTextSizeSp,
        pronunciationAligned = pronunciationAligned,
        fauxWordTimingEnabled = fauxWordTimingEnabled,
        line = line,
        companionBackground = companionBackground,
        active = true,
        paused = false,
        distance = 0,
        userScrolling = true,
        nonCurrentLineBlurEnabled = false,
        currentPositionMs = currentPositionMs,
        showTranslation = showTranslation,
        showPronunciation = showPronunciation,
        showRuby = showRuby,
        pronunciationBelow = pronunciationBelow,
        fontFamily = fontFamily,
        translationFontFamily = translationFontFamily,
        fontWeight = fontWeight,
        fontScale = fontScale,
        secondaryFontScale = secondaryFontScale,
        primaryTextSizeSp = primaryTextSizeSp,
        secondaryTextSizeSp = secondaryTextSizeSp,
        fontPaddingForTallGlyphs = fontPaddingForTallGlyphs,
        defaultTextAlign = defaultTextAlign,
        contentColor = contentColor,
        wordLiftEnabled = wordLiftEnabled,
        sustainThresholdMs = sustainThresholdMs,
        sustainGlowScale = sustainGlowScale,
        wordLiftScale = wordLiftScale,
        singleLine = singleLine,
        inlineStaticSecondaryText = inlineStaticSecondaryText,
        inlineStaticSecondaryWords = inlineStaticSecondaryWords,
        mergeInlineSecondary = mergeInlineSecondary,
        statusBarMarquee = statusBarMarquee,
        followWordFocus = followWordFocus,
        lineProgressScroll = lineProgressScroll,
        wordFocusScroll = wordFocusScroll,
        reservePronunciationRow = reservePronunciationRow,
        reserveTranslationRow = reserveTranslationRow,
        unsungAlpha = unsungAlpha,
        secondaryAlpha = secondaryAlpha,
        showBackgroundText = showBackgroundText,
        interactive = interactive,
        primaryOutlineColor = primaryOutlineColor,
        primaryOutlineWidth = primaryOutlineWidth,
        primaryGlowColor = primaryGlowColor,
        primaryGlowRadius = primaryGlowRadius,
        currentPositionState = currentPositionState,
        onClick = {},
        onDoubleClick = {},
        onLongClick = {},
        modifier = modifier
    )
}

@Composable
internal fun AppleMusicLyricLine(
    line: LyricLine,
    active: Boolean,
    paused: Boolean = false,
    distance: Int,
    userScrolling: Boolean,
    nonCurrentLineBlurEnabled: Boolean,
    nonCurrentLineBlurPercent: Int = 100,
    currentPositionMs: Long,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    showRuby: Boolean = true,
    primaryActive: Boolean = active,
    backgroundActive: Boolean = active,
    pronunciationBelow: Boolean,
    fontFamily: FontFamily?,
    translationFontFamily: FontFamily?,
    fontWeight: FontWeight,
    fontScale: Float,
    secondaryFontScale: Float,
    primaryTextSizeSp: Float,
    secondaryTextSizeSp: Float,
    fontPaddingForTallGlyphs: Boolean = false,
    defaultTextAlign: TextAlign,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    sustainThresholdMs: Int = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
    sustainGlowScale: Float = 1f,
    wordLiftScale: Float = 1f,
    singleLine: Boolean = false,
    inlineStaticSecondaryText: String = "",
    inlineStaticSecondaryWords: List<LyricWord> = emptyList(),
    mergeInlineSecondary: Boolean = false,
    statusBarMarquee: Boolean = false,
    followWordFocus: Boolean = false,
    /** Duration-synced horizontal scroll for an overflowing single-line lyric (#727). */
    lineProgressScroll: Boolean = false,
    /** Word-synced horizontal scroll for an overflowing single-line lyric (#815 ⑥-②). */
    wordFocusScroll: Boolean = false,
    /** Reserve empty secondary slots so the primary row keeps a fixed vertical position (#727). */
    reservePronunciationRow: Boolean = false,
    reserveTranslationRow: Boolean = false,
    /** Desktop override for the unsung-word dim alpha; null follows the shared lyric setting. */
    unsungAlpha: Float? = null,
    /**
     * #781: whole-line alpha for the active line when it carries no explicit word timing —
     * the dim/bright state of a line-timed current row. 1f keeps the original full brightness.
     */
    untimedLineAlpha: Float = 1f,
    /** Base alpha for inactive lines; 0.24f reproduces the original appearance. */
    inactiveOpacityBase: Float = 0.24f,
    secondaryAlpha: Float = 0.74f,
    reserveExtraLyricSpace: Boolean = false,
    interactive: Boolean = true,
    showBackgroundText: Boolean = true,
    onClick: () -> Unit,
    onBackgroundClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)?,
    onLongClick: () -> Unit,
    onWordClick: ((Long) -> Unit)? = null,
    onTapFraction: ((Float) -> Unit)? = null,
    /**
     * #727: fired once when a fraction scrub ends — on the release after a horizontal drag,
     * and immediately after a tap's fraction emission so taps keep their instant seek.
     */
    onDragEnd: (() -> Unit)? = null,
    /**
     * #815.5: seek fraction for a tap-only row. Like [onTapFraction] the tapped x position
     * becomes a seek, but — unlike it — this never arms the horizontal drag/scrub gesture.
     */
    onTapSeekFraction: ((Float) -> Unit)? = null,
    touchFeedbackEnabled: Boolean = false,
    showPrimaryText: Boolean = true,
    primaryOutlineColor: Color? = null,
    primaryOutlineWidth: Float = 0f,
    primaryGlowColor: Color? = null,
    primaryGlowRadius: Float = 0f,
    currentPositionState: State<Long>? = null,
    renderStyle: LyricRenderStyle? = null,
    backgroundTextSizeSp: Float = renderStyle?.backgroundSizeSp ?: (secondaryTextSizeSp * fontScale * secondaryFontScale),
    pronunciationAligned: Boolean = renderStyle?.pronunciationAligned ?: false,
    fauxWordTimingEnabled: Boolean = renderStyle?.fauxWordTimingEnabled ?: false,
    onLayoutPlan: ((VocalLayoutPlan) -> Unit)? = null,
    companionBackground: LyricLine? = null,
    modifier: Modifier = Modifier
) {
    androidx.compose.runtime.SideEffect { com.ella.music.player.LyricRenderMetrics.composed() }
    val resolvedRenderStyle = if (renderStyle != null) {
        renderStyle
    } else {
        val visualStyle = rememberLyricVisualStylePreferences()
        LyricRenderStyle(
            primarySizeSp = primaryTextSizeSp,
            backgroundSizeSp = backgroundTextSizeSp,
            secondarySizeSp = secondaryTextSizeSp,
            fontScale = fontScale,
            secondaryFontScale = secondaryFontScale,
            pronunciationAligned = pronunciationAligned,
            pronunciationBelow = pronunciationBelow,
            fauxWordTimingEnabled = fauxWordTimingEnabled,
            showRuby = showRuby,
            showPronunciation = showPronunciation,
            showTranslation = showTranslation,
            wordLiftEnabled = wordLiftEnabled,
            sustainThresholdMs = sustainThresholdMs,
            unsungWordAlpha = unsungAlpha,
            untimedLineAlpha = untimedLineAlpha,
            inactiveOpacityBase = inactiveOpacityBase,
            rainbowEnabled = visualStyle.rainbowEnabled,
            hdrHighlightEnabled = visualStyle.hdrHighlightEnabled,
            sharedUnsungOpacity = visualStyle.sharedUnsungOpacity
        )
    }
    val simulateReading = resolvedRenderStyle.fauxWordTimingEnabled
    val alignPronunciation = resolvedRenderStyle.pronunciationAligned
    val backgroundSizeSp = resolvedRenderStyle.backgroundSizeSp
    // A mini player is a primary-vocal surface. Do not leave a blank row behind when the source
    // contains an accompaniment-only x-bg line that has intentionally been hidden.
    if (!showBackgroundText && line.text.isBlank() &&
        line.translation.isNullOrBlank() && line.pronunciation.isNullOrBlank()
    ) return
    // A presentation policy may intentionally hide the primary row (for example, the previous
    // line in a top-aligned translated preview). Avoid measuring an empty placeholder when that
    // source line has no secondary text to show.
    if (!showPrimaryText && line.translation.isNullOrBlank() && line.pronunciation.isNullOrBlank()) return
    val textAlign = line.duetTextAlign(defaultTextAlign)
    // Do not unwrap these with `by`. A composition-scope read makes every frame of the 120-140 ms
    // focus transition recompose the row and rebuild its TextStyles, which re-lays out every
    // glyph of every visible line -- the source of the ~300 ms frames when the active line moves.
    // Read inside graphicsLayer instead so the transition only invalidates the layer.
    val referenceMotion = LocalReferenceLyricMotion.current
    val scale = animateFloatAsState(
        targetValue = if (active) 1f else if (referenceMotion) 0.98f else 0.91f,
        animationSpec = tween(durationMillis = if (referenceMotion) 450 else 140, easing = if (referenceMotion) ReferenceLyricEasing else FastOutSlowInEasing),
        label = "appleLyricsScale"
    )
    val inactiveBase = inactiveOpacityBase.coerceIn(0f, 1f)
    val lineAlpha = animateFloatAsState(
        targetValue = when {
            // A paused reveal keeps every row readable regardless of the unsung override.
            paused -> 1f
            // #781: a line-timed current line has no karaoke reveal of its own, so its whole
            // row takes the configured unsung opacity; word-timed rows stay at full brightness.
            active && !line.hasExplicitWordTiming -> untimedLineAlpha.coerceIn(0f, 1f)
            active -> 1f
            // The original curve was `0.24 - |distance| * 0.025`, floored at 0.13. Scale the
            // base, decay and floor together so custom opacities keep the same fade shape.
            else -> (inactiveBase * (1f - abs(distance) * (0.025f / 0.24f)))
                .coerceAtLeast(inactiveBase * (0.13f / 0.24f))
        },
        animationSpec = tween(durationMillis = if (referenceMotion) 450 else 120, easing = if (referenceMotion) ReferenceLyricEasing else FastOutSlowInEasing),
        label = "appleLyricsAlpha"
    )
    val primaryStyle = TextStyle(
        fontSize = (primaryTextSizeSp * fontScale).sp,
        // Custom typefaces can draw beyond their declared ascent/descent. The desktop overlay
        // also lifts each sung word, so keep real font padding and a little extra line-height
        // instead of clipping tall glyphs against the karaoke row's measured bounds.
        lineHeight = (primaryTextSizeSp * fontScale * if (fontPaddingForTallGlyphs) 1.38f else 1.18f).sp,
        fontWeight = if (active) fontWeight else FontWeight.Bold,
        fontFamily = fontFamily,
        color = contentColor,
        textAlign = textAlign,
        shadow = null,
        platformStyle = if (fontPaddingForTallGlyphs) {
            PlatformTextStyle(includeFontPadding = true)
        } else PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            trim = if (fontPaddingForTallGlyphs) androidx.compose.ui.text.style.LineHeightStyle.Trim.None
                else androidx.compose.ui.text.style.LineHeightStyle.Trim.Both
        )
    )
    val secondaryStyle = TextStyle(
        fontSize = (secondaryTextSizeSp * fontScale * secondaryFontScale).sp,
        lineHeight = (secondaryTextSizeSp * fontScale * secondaryFontScale * 1.28f).sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = translationFontFamily,
        color = contentColor.copy(alpha = secondaryAlpha.coerceIn(0f, 1f)),
        textAlign = textAlign,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
            androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
            androidx.compose.ui.text.style.LineHeightStyle.Trim.Both
        )
    )
    val rubyFontSize = (primaryTextSizeSp * fontScale * 0.40f).coerceIn(9.5f, 13.5f)
    val rubyStyle = TextStyle(
        fontSize = rubyFontSize.sp,
        lineHeight = (rubyFontSize * 1.15f).sp,
        fontWeight = FontWeight.Medium,
        fontFamily = translationFontFamily,
        letterSpacing = (-0.25).sp,
        color = contentColor.copy(alpha = secondaryAlpha.coerceIn(0f, 1f)),
        textAlign = TextAlign.Center
    )

    val isRtl = remember(line.text) {
        line.text.isRtlText()
    }
    val primaryHitState = remember(line) { VocalHitTestState() }
    val bgHitState = remember(companionBackground) { VocalHitTestState() }

    CompositionLocalProvider(LocalLayoutDirection provides (if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    primaryHitState.rowCoords = coords
                }
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                    alpha = lineAlpha.value
                    // Fade each draw command instead of compositing the row off-screen, so the
                    // dim/bright karaoke passes keep blending exactly as they did when the row
                    // alpha lived in the text colors.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    translationY = if (referenceMotion) 0f else (distance * -2f) * density
                    transformOrigin = TransformOrigin(
                        pivotFractionX = when (textAlign) {
                            TextAlign.End -> if (isRtl) 0f else 1f
                            TextAlign.Center -> 0.5f
                            else -> if (isRtl) 1f else 0f
                        },
                        pivotFractionY = 0.5f
                    )
                }
            .then(
                if (
                    nonCurrentLineBlurEnabled && nonCurrentLineBlurPercent > 0 &&
                    // Preserve the feathered focus gradient for every non-current row. The
                    // distance-dependent blur is part of the lyric visual hierarchy, not merely
                    // a decoration for the nearest pair.
                    !userScrolling && !active && abs(distance) >= 2
                ) {
                    Modifier.blur(
                        ((2 + abs(distance)) * nonCurrentLineBlurPercent.coerceIn(0, 100) / 100f).dp
                    )
                } else {
                    Modifier
                }
            )
            .then(
                if (interactive) {
                    Modifier.appleMusicTouchRipple(
                        key = line,
                        color = contentColor,
                        feedbackEnabled = touchFeedbackEnabled,
                        onTap = { offset, width ->
                            val fractionHandler = onTapFraction ?: onTapSeekFraction
                            if (fractionHandler == null) {
                                val wordStartMs = if (onWordClick != null) {
                                    primaryHitState.hitWordStartMs(offset)
                                } else {
                                    null
                                }
                                if (wordStartMs != null) {
                                    onWordClick?.invoke(wordStartMs)
                                } else {
                                    onClick()
                                }
                            } else {
                                fractionHandler((offset.x / width.coerceAtLeast(1f)).coerceIn(0f, 1f))
                                // A tap previews and immediately commits the touched fraction —
                                // the same instant seek the opening row always performed.
                                if (onTapFraction != null) onDragEnd?.invoke()
                            }
                        },
                        // Only the scrub handler arms the drag branch; a tap-only row keeps
                        // the plain tap detector so a horizontal drag never seeks (#815.5).
                        onDragFraction = onTapFraction,
                        onDragEnd = onDragEnd,
                        onDoubleTap = onDoubleClick,
                        onLongPress = onLongClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 2.dp),
        horizontalAlignment = when (textAlign) {
            TextAlign.End -> Alignment.End
            TextAlign.Center -> Alignment.CenterHorizontally
            else -> Alignment.Start
        }
    ) {
        val backgroundBlockText = companionBackground?.text?.trim().orEmpty()
        val showBackgroundBlock = showBackgroundText &&
            companionBackground != null &&
            (active || backgroundActive) &&
            backgroundBlockText.isNotBlank() &&
            line.text.isNotBlank()
        val bgAuxAlphaFactor = combinedVocalAuxiliaryAlphaFactor(
            isCombinedRow = showBackgroundBlock,
            lineActive = active,
            vocalActive = backgroundActive,
            paused = paused,
            unsungAlpha = unsungAlpha
        )
        val primaryAuxAlphaFactor = combinedVocalAuxiliaryAlphaFactor(
            isCombinedRow = showBackgroundBlock,
            lineActive = active,
            vocalActive = primaryActive,
            paused = paused,
            unsungAlpha = unsungAlpha
        )
        val readingClock = currentPositionState ?: rememberUpdatedState(currentPositionMs)
        val readingAlpha = unsungAlpha ?: DefaultKaraokeDimAlphaFactor
        val renderBackgroundBlock: @Composable (Boolean) -> Unit = { abovePrimary ->
            val bgLine = companionBackground!!
            val bgWords = remember(bgLine) { bgLine.toDisplayWords() }
            val bgTranslation = bgLine.translation
                ?.takeIf { showTranslation && it.isNotBlank() }
            val bgPronunciation = bgLine.pronunciation.orEmpty()
            val bgPronWords = remember(bgLine) { bgLine.toPronunciationWords() }
            val bgHasExplicitRuby = bgLine.hasExplicitRuby
            val bgRubySegments = bgLine.parts
            val bgPlacement = resolvePronunciationPlacement(
                baseText = backgroundBlockText,
                primaryWords = bgWords,
                pronunciation = bgPronunciation,
                pronunciationWords = bgPronWords,
                hasExplicitRuby = bgHasExplicitRuby,
                showPronunciation = showPronunciation,
                allowInlineRuby = alignPronunciation
            )
            val bgInlineRuby = bgPlacement == PronunciationPlacement.INLINE_RUBY
            val bgShowPronAbove = bgPlacement == PronunciationPlacement.SEPARATE_ROW && !pronunciationBelow
            val bgShowPronBelow = bgPlacement == PronunciationPlacement.SEPARATE_ROW && pronunciationBelow
            val bgRubyFontSize = (backgroundSizeSp * 0.56f).coerceIn(8.5f, 11.5f)
            val bgRubyStyle = rubyStyle.copy(
                fontSize = bgRubyFontSize.sp,
                lineHeight = (bgRubyFontSize * 1.15f).sp,
                color = rubyStyle.color.copy(alpha = rubyStyle.color.alpha * bgAuxAlphaFactor)
            )
            val bgAuxTextStyle = secondaryStyle.copy(color = contentColor.copy(alpha = 0.62f * bgAuxAlphaFactor))
            val bgPrimaryTextStyle = secondaryStyle.copy(
                fontSize = backgroundSizeSp.sp, lineHeight = (backgroundSizeSp * 1.18f).sp,
                color = contentColor.copy(alpha = 0.72f * if (bgWords.isEmpty()) bgAuxAlphaFactor else 1f)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        bgHitState.rowCoords = coords
                    }
                    .then(
                        if (interactive && onBackgroundClick != null && onTapFraction == null && onTapSeekFraction == null) {
                            Modifier.appleMusicTouchRipple(
                                key = "${line.timeMs}-bg-${bgLine.id.ifBlank { backgroundBlockText }}",
                                color = contentColor,
                                feedbackEnabled = touchFeedbackEnabled,
                                onTap = { offset, _ ->
                                    val wordStartMs = if (onWordClick != null) {
                                        bgHitState.hitWordStartMs(offset)
                                    } else {
                                        null
                                    }
                                    if (wordStartMs != null) {
                                        onWordClick?.invoke(wordStartMs)
                                    } else {
                                        onBackgroundClick()
                                    }
                                },
                                onDoubleTap = onDoubleClick,
                                onLongPress = onLongClick
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(top = if (abovePrimary) 0.dp else 4.dp, bottom = if (abovePrimary) 4.dp else 0.dp)
            ) {
                if (bgShowPronAbove) {
                    val bgPronFollowBody = bgPronWords.isEmpty() && simulateReading && bgPronunciation.isNotBlank()
                    TimedReadingText(
                        text = bgPronunciation,
                        words = bgPronWords,
                        position = readingClock,
                        active = backgroundActive,
                        unsungAlpha = readingAlpha,
                        style = bgAuxTextStyle,
                        singleLine = singleLine,
                        progressProvider = if (bgPronFollowBody) { clock -> vocalBodySungCharFraction(bgLine, clock) } else null,
                        timedParts = bgLine.pronunciationTrack?.parts.orEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp)
                    )
                }
                TimedLyricText(
                    text = backgroundBlockText,
                    words = bgWords,
                    positionMs = currentPositionMs,
                    positionClock = currentPositionState,
                    active = backgroundActive,
                    style = bgPrimaryTextStyle,
                    contentColor = contentColor,
                    wordLiftEnabled = wordLiftEnabled,
                    sustainThresholdMs = sustainThresholdMs,
                    wordLiftScale = wordLiftScale,
                    sustainGlowScale = sustainGlowScale,
                    unsungAlpha = unsungAlpha,
                    pronunciation = if (bgInlineRuby) bgPronunciation else "",
                    pronunciationWords = if (bgInlineRuby) bgPronWords else emptyList(),
                    rubyStyle = if (bgInlineRuby || (bgHasExplicitRuby && showRuby)) bgRubyStyle else null,
                    rubyBelow = if (bgInlineRuby) pronunciationBelow else false,
                    splitRubyByCharacter = bgInlineRuby && !bgHasExplicitRuby && (bgWords.isNotEmpty() || bgPronWords.isNotEmpty()),
                    showRuby = showRuby,
                    explicitRubySegments = bgRubySegments,
                    outlineColor = primaryOutlineColor,
                    outlineWidth = primaryOutlineWidth,
                    singleLine = singleLine,
                    onLayoutPlan = { plan -> bgHitState.plan = plan },
                    onCanvasPositioned = { coords -> bgHitState.canvasCoords = coords },
                    renderStyle = resolvedRenderStyle,
                    isOpeningMetadata = bgLine.isOpeningMetadata,
                    sourceParts = if (bgLine.hasExplicitWordTiming || bgLine.hasExplicitRuby || bgLine.isOpeningMetadata) bgLine.parts else emptyList(),
                    sourceHasExplicitWordTiming = bgLine.hasExplicitWordTiming || bgLine.isOpeningMetadata,
                    modifier = Modifier.fillMaxWidth()
                )
                if (bgShowPronBelow) {
                    val bgPronFollowBody = bgPronWords.isEmpty() && simulateReading && bgPronunciation.isNotBlank()
                    TimedReadingText(
                        text = bgPronunciation,
                        words = bgPronWords,
                        position = readingClock,
                        active = backgroundActive,
                        unsungAlpha = readingAlpha,
                        style = bgAuxTextStyle,
                        singleLine = singleLine,
                        progressProvider = if (bgPronFollowBody) { clock -> vocalBodySungCharFraction(bgLine, clock) } else null,
                        timedParts = bgLine.pronunciationTrack?.parts.orEmpty(),
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                }
                if (bgTranslation != null) {
                    LyricAuxiliaryText(
                        text = bgTranslation,
                        style = bgAuxTextStyle,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
                    )
                }
            }
        }

        val backgroundBeforePrimary = companionBackground != null && companionBackground.timeMs < line.timeMs
        if (showBackgroundBlock && backgroundBeforePrimary) {
            renderBackgroundBlock(true)
        }

        val isBackgroundOnlyLine = line.isBackground
        val lineDisplayWords = remember(line) { line.toDisplayWords() }
        val linePronWords = remember(line) { line.toPronunciationWords() }
        val effectivePrimaryStyle = if (isBackgroundOnlyLine) {
            secondaryStyle.copy(
                fontSize = backgroundSizeSp.sp, lineHeight = (backgroundSizeSp * 1.18f).sp,
                fontWeight = if (backgroundActive) fontWeight else FontWeight.SemiBold,
                color = contentColor.copy(alpha = 0.72f)
            )
        } else if (primaryAuxAlphaFactor < 1f && lineDisplayWords.isEmpty()) {
            primaryStyle.copy(color = primaryStyle.color.copy(alpha = primaryStyle.color.alpha * primaryAuxAlphaFactor))
        } else {
            primaryStyle
        }
        val effectiveSecondaryStyle = if (isBackgroundOnlyLine) {
            val bgSubSize = (secondaryTextSizeSp * fontScale * secondaryFontScale * 0.90f).coerceAtLeast(10f)
            secondaryStyle.copy(
                fontSize = bgSubSize.sp,
                lineHeight = (bgSubSize * 1.24f).sp,
                color = contentColor.copy(alpha = 0.62f)
            )
        } else if (primaryAuxAlphaFactor < 1f) {
            secondaryStyle.copy(color = secondaryStyle.color.copy(alpha = secondaryStyle.color.alpha * primaryAuxAlphaFactor))
        } else {
            secondaryStyle
        }
        val effectiveRubyStyle = if (isBackgroundOnlyLine) {
            val bgOnlyRubySize = (backgroundSizeSp * 0.56f).coerceIn(8.5f, 11.5f)
            rubyStyle.copy(
                fontSize = bgOnlyRubySize.sp,
                lineHeight = (bgOnlyRubySize * 1.15f).sp,
                color = rubyStyle.color.copy(alpha = rubyStyle.color.alpha * 0.72f)
            )
        } else if (primaryAuxAlphaFactor < 1f) {
            rubyStyle.copy(color = rubyStyle.color.copy(alpha = rubyStyle.color.alpha * primaryAuxAlphaFactor))
        } else {
            rubyStyle
        }
        val effectivePrimaryActive = if (isBackgroundOnlyLine) backgroundActive else primaryActive
        val pronunciation = line.pronunciation.orEmpty()
        val drawPronunciationWords = linePronWords
        val pronProgressProvider: ((Long) -> Float)? = remember(line, linePronWords, simulateReading, pronunciation) {
            if (linePronWords.isEmpty() && simulateReading && pronunciation.isNotBlank()) {
                { clock -> vocalBodySungCharFraction(line, clock) }
            } else {
                null
            }
        }
        val pronPlacement = resolvePronunciationPlacement(
            line = line,
            showPronunciation = showPronunciation,
            allowInlineRuby = alignPronunciation
        )
        val inlineRuby = pronPlacement == PronunciationPlacement.INLINE_RUBY
        val showPronunciationAbove = pronPlacement == PronunciationPlacement.SEPARATE_ROW && !pronunciationBelow
        val showPronunciationBelow = pronPlacement == PronunciationPlacement.SEPARATE_ROW && pronunciationBelow
        if (showPronunciationAbove) {
            TimedReadingText(
                text = pronunciation,
                words = drawPronunciationWords,
                position = readingClock,
                active = effectivePrimaryActive,
                unsungAlpha = readingAlpha,
                style = effectiveSecondaryStyle,
                singleLine = singleLine,
                progressProvider = pronProgressProvider,
                timedParts = line.pronunciationTrack?.parts.orEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(appleMusicLyricStackedSecondaryPadding(aboveOriginal = true))
                    .then(if (singleLine) Modifier.basicMarquee() else Modifier)
            )
        } else if (
            reservePronunciationRow && showPronunciation && !pronunciationBelow &&
            pronunciation.isBlank() && !inlineRuby
        ) {
            // Another line in this set carries pronunciation; hold the slot so the original
            // text does not bounce up into it on lines without one (#727).
            ReservedSecondaryRow(secondaryStyle = secondaryStyle, aboveOriginal = true)
        }
        val primaryText = line.text.ifBlank { "♪" }
        val primaryWords = if (inlineRuby && linePronWords.size > 1 && lineDisplayWords.isEmpty() && primaryText.isNotBlank()) {
            listOf(
                LyricWord(
                    text = primaryText,
                    startMs = line.timeMs,
                    endMs = line.endMs
                )
            )
        } else {
            lineDisplayWords
        }
        var primaryTopOffsetPx by remember(line) { mutableFloatStateOf(0f) }
        val hasInlineSecondary = singleLine && inlineStaticSecondaryText.isNotBlank()
        if (showPrimaryText && hasInlineSecondary && mergeInlineSecondary) {
            // "Merge secondary into primary" is a presentation mode, not an end-of-line effect:
            // it must stay inline from the first word for both word-timed and line-timed lyrics.
            StatusBarMergedTimedLyricRow(
                primaryText = primaryText,
                primaryWords = primaryWords,
                secondaryText = inlineStaticSecondaryText,
                positionMs = currentPositionMs,
                positionClock = currentPositionState,
                active = effectivePrimaryActive,
                primaryStyle = primaryStyle,
                contentColor = contentColor,
                secondaryAlpha = secondaryAlpha,
                wordLiftEnabled = wordLiftEnabled,
                wordLiftScale = wordLiftScale,
                sustainThresholdMs = sustainThresholdMs,
                textAlign = textAlign
            )
        } else if (showPrimaryText && hasInlineSecondary) {
            StatusBarSeparatedTimedLyricLines(
                primaryText = primaryText,
                primaryWords = primaryWords,
                secondaryText = inlineStaticSecondaryText,
                secondaryWords = inlineStaticSecondaryWords,
                positionMs = currentPositionMs,
                positionClock = currentPositionState,
                active = effectivePrimaryActive,
                primaryStyle = primaryStyle,
                secondaryStyle = secondaryStyle,
                contentColor = contentColor,
                wordLiftEnabled = wordLiftEnabled,
                sustainThresholdMs = sustainThresholdMs,
                wordLiftScale = wordLiftScale,
                statusBarMarquee = statusBarMarquee,
                followWordFocus = followWordFocus
            )
        } else if (showPrimaryText) {
            TimedLyricText(
                text = primaryText,
                words = primaryWords,
                positionMs = currentPositionMs,
                positionClock = currentPositionState,
                active = effectivePrimaryActive,
                style = effectivePrimaryStyle,
                contentColor = contentColor,
                wordLiftEnabled = wordLiftEnabled,
                wordLiftScale = wordLiftScale,
                sustainThresholdMs = sustainThresholdMs,
                sustainGlowScale = sustainGlowScale,
                singleLine = singleLine,
                statusBarMarquee = statusBarMarquee,
                followWordFocus = followWordFocus,
                unsungAlpha = unsungAlpha,
                lineProgressScroll = lineProgressScroll,
                wordFocusScroll = wordFocusScroll,
                lineStartMs = line.timeMs,
                lineEndMs = line.endMs,
                pronunciation = if (inlineRuby) pronunciation else "",
                pronunciationWords = if (inlineRuby) linePronWords else emptyList(),
                rubyStyle = if (inlineRuby || (line.hasExplicitRuby && showRuby)) effectiveRubyStyle else null,
                rubyBelow = if (inlineRuby) pronunciationBelow else false,
                splitRubyByCharacter = inlineRuby && !line.hasExplicitRuby && (lineDisplayWords.isNotEmpty() || linePronWords.isNotEmpty()),
                showRuby = showRuby,
                explicitRubySegments = line.parts,
                outlineColor = primaryOutlineColor,
                outlineWidth = primaryOutlineWidth,
                glowColor = primaryGlowColor,
                glowRadius = primaryGlowRadius,
                onCanvasPositioned = { coords -> primaryHitState.canvasCoords = coords },
                onLayoutPlan = { plan ->
                    primaryHitState.plan = plan
                    onLayoutPlan?.invoke(
                        plan.copy(
                            primaryTopPx = primaryTopOffsetPx,
                            primaryBottomPx = primaryTopOffsetPx + plan.totalHeightPx
                        )
                    )
                },
                renderStyle = resolvedRenderStyle,
                isOpeningMetadata = line.isOpeningMetadata,
                sourceParts = if (
                    primaryWords === lineDisplayWords &&
                    !(inlineRuby && !line.hasExplicitRuby && (lineDisplayWords.isNotEmpty() || linePronWords.isNotEmpty())) &&
                    (line.hasExplicitWordTiming || line.hasExplicitRuby || line.isOpeningMetadata)
                ) line.parts else emptyList(),
                sourceHasExplicitWordTiming = if (primaryWords === lineDisplayWords) (line.hasExplicitWordTiming || line.isOpeningMetadata) else primaryWords.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        primaryTopOffsetPx = coords.positionInParent().y
                    }
            )
        }
        if (showPronunciationBelow) {
            TimedReadingText(
                text = pronunciation,
                words = drawPronunciationWords,
                position = readingClock,
                active = effectivePrimaryActive,
                unsungAlpha = readingAlpha,
                style = effectiveSecondaryStyle,
                singleLine = singleLine,
                progressProvider = pronProgressProvider,
                timedParts = line.pronunciationTrack?.parts.orEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(appleMusicLyricStackedSecondaryPadding(aboveOriginal = false))
                    .then(if (singleLine) Modifier.basicMarquee() else Modifier)
            )
        } else if (
            reservePronunciationRow && showPronunciation && pronunciationBelow &&
            pronunciation.isBlank() && !inlineRuby
        ) {
            ReservedSecondaryRow(secondaryStyle = secondaryStyle, aboveOriginal = false)
        }
        val translationText = line.translation
            ?.takeIf { showTranslation && it.isNotBlank() }
        if (translationText != null) {
            LyricAuxiliaryText(
                text = translationText,
                style = effectiveSecondaryStyle,
                maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                softWrap = !singleLine,
                overflow = TextOverflow.Clip,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(appleMusicLyricStackedSecondaryPadding(aboveOriginal = false))
                    .then(if (singleLine) Modifier.basicMarquee() else Modifier)
            )
        } else if (reserveTranslationRow && showTranslation) {
            // The song has translations elsewhere; keep this line's translation slot occupied
            // so its original text stays at the same height as on translated lines (#727).
            ReservedSecondaryRow(secondaryStyle = secondaryStyle, aboveOriginal = false)
        }
        if (showBackgroundBlock && !backgroundBeforePrimary) {
            renderBackgroundBlock(false)
        }
    }
    }
}

/**
 * An invisible row with the exact metrics of a stacked secondary line. The floating desktop
 * lyric renders it on lines that lack pronunciation/translation while other lines in the same
 * song have them, so the original text keeps a fixed vertical position across lines (#727).
 */
internal fun combinedVocalAuxiliaryAlphaFactor(
    isCombinedRow: Boolean,
    lineActive: Boolean,
    vocalActive: Boolean,
    paused: Boolean,
    unsungAlpha: Float?
): Float = if (isCombinedRow && lineActive && !paused && !vocalActive) {
    (unsungAlpha ?: DefaultKaraokeDimAlphaFactor).coerceIn(0f, 1f)
} else {
    1f
}

private class VocalHitTestState {
    var rowCoords: androidx.compose.ui.layout.LayoutCoordinates? = null
    var canvasCoords: androidx.compose.ui.layout.LayoutCoordinates? = null
    var plan: VocalLayoutPlan? = null

    fun hitWordStartMs(tapOffsetInRow: Offset): Long? {
        val targets = plan?.wordTargets ?: return null
        if (targets.isEmpty()) return null
        val row = rowCoords ?: return null
        val canvas = canvasCoords ?: return null
        if (!row.isAttached || !canvas.isAttached) return null
        val localOffset = canvas.localPositionOf(row, tapOffsetInRow)
        return targets.firstOrNull { localOffset in it.bounds }?.startMs
    }
}

@Composable
private fun ReservedSecondaryRow(secondaryStyle: TextStyle, aboveOriginal: Boolean) {
    BasicText(
        text = " ",
        style = secondaryStyle,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = Modifier
            .fillMaxWidth()
            .padding(appleMusicLyricStackedSecondaryPadding(aboveOriginal = aboveOriginal))
            .alpha(0f)
    )
}

@Composable
internal fun Modifier.appleMusicTouchRipple(
    key: Any?,
    color: Color,
    feedbackEnabled: Boolean,
    onTap: (Offset, Float) -> Unit,
    onDragFraction: ((Float) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null
): Modifier {
    val progress = remember(key, feedbackEnabled) { androidx.compose.animation.core.Animatable(1f) }
    var origin by remember(key, feedbackEnabled) { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    return drawWithContent {
        val animatedProgress = progress.value
        if (feedbackEnabled && animatedProgress < 1f) {
            val radius = hypot(
                maxOf(origin.x, size.width - origin.x),
                maxOf(origin.y, size.height - origin.y)
            ) * animatedProgress
            clipRect {
                drawCircle(
                    color = color.copy(alpha = 0.16f * (1f - animatedProgress)),
                    radius = radius,
                    center = origin
                )
            }
        }
        drawContent()
    }.pointerInput(key, feedbackEnabled, onTap, onDragFraction, onDragEnd, onDoubleTap, onLongPress) {
        if (onDragFraction == null) {
            detectTapGestures(
                onPress = { offset ->
                    if (feedbackEnabled) {
                        origin = offset
                        scope.launch {
                            progress.stop()
                            progress.snapTo(0f)
                            progress.animateTo(
                                targetValue = 1f,
                                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                            )
                        }
                    }
                    tryAwaitRelease()
                },
                onTap = { offset -> onTap(offset, size.width.toFloat()) },
                onDoubleTap = onDoubleTap?.let { callback -> { callback() } },
                onLongPress = onLongPress?.let { callback -> { callback() } }
            )
            return@pointerInput
        }
        val fractionHandler = onDragFraction
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown()
            if (feedbackEnabled) {
                origin = down.position
                scope.launch {
                    progress.stop()
                    progress.snapTo(0f)
                    progress.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
                    )
                }
            }
            var dragging = false
            var longPressed = false
            // Lets the finally-block skip a second release callback after a normal drag-up.
            var dragReleased = false
            val width = size.width.toFloat().coerceAtLeast(1f)
            val longPressJob = onLongPress?.let { callback ->
                scope.launch {
                    delay(viewConfiguration.longPressTimeoutMillis)
                    if (!dragging) {
                        longPressed = true
                        callback()
                    }
                }
            }
            fun emitFraction(x: Float) {
                fractionHandler((x / width).coerceIn(0f, 1f))
            }
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        longPressJob?.cancel()
                        if (!dragging && !longPressed) {
                            onTap(change.position, width)
                        } else if (dragging) {
                            // #727: one last scrub sample at the release position, then the
                            // caller commits a single seek instead of live-seeking every move.
                            emitFraction(change.position.x)
                            dragReleased = true
                            onDragEnd?.invoke()
                        }
                        break
                    }
                    val dx = change.position.x - down.position.x
                    if (!dragging && abs(dx) >= touchSlop) {
                        dragging = true
                        longPressJob?.cancel()
                    }
                    if (dragging) {
                        emitFraction(change.position.x)
                        change.consume()
                    }
                }
            } finally {
                // If the gesture is torn down mid-drag (recomposition restart, lost pointer
                // capture) the preview must still end at the last reported position instead
                // of sticking on the seek bar.
                if (dragging && !dragReleased) onDragEnd?.invoke()
            }
        }
    }
}

@Composable
private fun StatusBarSeparatedTimedLyricLines(
    primaryText: String,
    primaryWords: List<LyricWord>,
    secondaryText: String,
    secondaryWords: List<LyricWord>,
    positionMs: Long,
    positionClock: State<Long>?,
    active: Boolean,
    primaryStyle: TextStyle,
    secondaryStyle: TextStyle,
    contentColor: Color,
    wordLiftEnabled: Boolean,
    wordLiftScale: Float,
    sustainThresholdMs: Int,
    statusBarMarquee: Boolean,
    followWordFocus: Boolean
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        TimedLyricText(
            text = primaryText,
            words = primaryWords,
            positionMs = positionMs,
            positionClock = positionClock,
            active = active,
            style = primaryStyle,
            contentColor = contentColor,
            wordLiftEnabled = wordLiftEnabled,
            wordLiftScale = wordLiftScale,
            sustainThresholdMs = sustainThresholdMs,
            singleLine = true,
            statusBarMarquee = statusBarMarquee,
            followWordFocus = followWordFocus,
            modifier = Modifier.fillMaxWidth()
        )
        TimedLyricText(
            text = secondaryText,
            words = secondaryWords,
            positionMs = positionMs,
            positionClock = positionClock,
            active = active,
            style = secondaryStyle,
            contentColor = contentColor,
            wordLiftEnabled = wordLiftEnabled,
            wordLiftScale = wordLiftScale,
            sustainThresholdMs = sustainThresholdMs,
            singleLine = true,
            statusBarMarquee = statusBarMarquee,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp)
        )
    }
}

@Composable
private fun StatusBarMergedTimedLyricRow(
    primaryText: String,
    primaryWords: List<LyricWord>,
    secondaryText: String,
    positionMs: Long,
    positionClock: State<Long>?,
    active: Boolean,
    primaryStyle: TextStyle,
    contentColor: Color,
    secondaryAlpha: Float,
    wordLiftEnabled: Boolean,
    wordLiftScale: Float,
    sustainThresholdMs: Int,
    textAlign: TextAlign
) {
    val primaryEndMs = remember(primaryWords) { primaryWords.maxOfOrNull { it.endMs } }
    val secondaryLiftDistance = with(LocalDensity.current) {
        maxOf(primaryStyle.fontSize.toPx() * 0.06f, 5f) * wordLiftScale.coerceIn(0f, 1f)
    }
    val contentAlignment = when (textAlign) {
        TextAlign.End -> Alignment.CenterEnd
        TextAlign.Center -> Alignment.Center
        else -> Alignment.CenterStart
    }
    // A single marquee owns both runs.  Measuring two independent fill-width Text nodes is what
    // previously made a long or multi-fragment secondary line wrap beneath the primary instead
    // of remaining part of the same status-bar row.
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .basicMarquee(),
        contentAlignment = contentAlignment
    ) {
        Row(
            // `width(IntrinsicSize.Max)` makes the marquee measure the combined primary and
            // secondary text as one unbounded run. Without it, a multi-fragment secondary
            // could receive the viewport constraint and wrap to a second visual row.
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .wrapContentWidth(unbounded = true),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TimedLyricText(
                text = primaryText,
                words = primaryWords,
                positionMs = positionMs,
            positionClock = positionClock,
                active = active,
                style = primaryStyle,
                contentColor = contentColor,
                wordLiftEnabled = wordLiftEnabled,
                wordLiftScale = wordLiftScale,
                sustainThresholdMs = sustainThresholdMs,
                singleLine = true,
                modifier = Modifier.wrapContentWidth(unbounded = true)
            )
            BasicText(
                text = " ${secondaryText.trim()}",
                style = primaryStyle.copy(
                    color = contentColor.copy(
                        alpha = primaryStyle.color.alpha * secondaryAlpha.coerceIn(0f, 1f)
                    ),
                    textAlign = TextAlign.Start
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                // A completed word stays lifted in the primary karaoke renderer.  Move the
                // static secondary as a whole by the same amount once the primary line ends so
                // the two pieces keep their baseline instead of visually splitting apart.
                modifier = Modifier.graphicsLayer {
                    val progress = if (active && wordLiftEnabled && primaryEndMs != null) {
                        (((positionClock?.value ?: positionMs) - primaryEndMs).toFloat() /
                            STATUS_BAR_SECONDARY_LIFT_DURATION_MS).coerceIn(0f, 1f)
                    } else 0f
                    translationY = -secondaryLiftDistance * progress
                }
            )
        }
    }
}

private const val STATUS_BAR_SECONDARY_LIFT_DURATION_MS = 120f

internal fun LyricLine.duetTextAlign(default: TextAlign): TextAlign = when {
    agent.equals("v2", true) -> TextAlign.End
    agent.equals("v1", true) -> TextAlign.Start
    else -> default
}
