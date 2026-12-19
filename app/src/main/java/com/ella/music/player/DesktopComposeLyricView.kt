package com.ella.music.player

import com.ella.music.data.parser.excludesPronunciationInference
import com.ella.music.data.parser.needsPhoneticAnnotation

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.display.PronunciationPlacement
import com.ella.music.data.lyrics.display.resolvePronunciationPlacement
import com.ella.music.data.model.LyricBackgroundVocal
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricRubySegment
import com.ella.music.data.model.LyricWord
import com.ella.music.ui.components.loadAndroidTypeface
import com.ella.music.ui.player.AppleMusicLyricSecondaryRowSpacing
import com.ella.music.ui.player.AppleMusicSingleLyricLine
import com.ella.music.ui.player.LocalLyricSustainTailExtended
import com.ella.music.ui.player.LocalLyricTextOutline
import com.ella.music.ui.player.LocalReferenceLyricMotion
import com.ella.music.ui.player.isInlineRubyPronunciation
import com.ella.music.ui.player.withPlayerFauxWordTiming
import kotlin.math.roundToInt

/**
 * #781 三.3: lead applied to the first timed word of a line when it opens at the line's own
 * timestamp (the opening-metadata case). Matches the bridge's ~250 ms position-anchor
 * cadence, so a sample landing just under the boundary still counts as inside the word.
 */
private const val OPENING_WORD_LEAD_MS = 250L

/** Compose-backed renderer for the system overlay and status-bar lyric surfaces. */
internal class DesktopComposeLyricView(context: Context) : FrameLayout(context) {
    var livePositionProvider: (() -> Long?)? = null
    var windowTouchHandler: ((View, MotionEvent) -> Boolean)? = null

    private val composeLifecycleOwner = DesktopComposeLifecycleOwner()
    private var currentLine by mutableStateOf(
        LyricLine(timeMs = 0L, text = "Halcyon", endMs = 4_000L)
    )
    private var currentInterlude by mutableStateOf<com.ella.music.ui.player.AppleMusicInterlude?>(null)
    private var currentPositionMs by mutableLongStateOf(0L)
    private var playbackRunning by mutableStateOf(true)
    private var fontScale by mutableFloatStateOf(1f)
    private var translationScale by mutableFloatStateOf(1.1f)
    private var opacityPercent by mutableIntStateOf(100)
    private var textColor by mutableIntStateOf(AndroidColor.WHITE)
    private var statusBarMode by mutableStateOf(false)
    private var statusBarSecondaryMode by mutableIntStateOf(SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_OFF)
    private var statusBarSecondaryOpacity by mutableIntStateOf(67)
    private var statusBarMergeSecondary by mutableStateOf(false)
    // Keep the two possible status-bar secondary sources independently.  The selected source is
    // resolved during composition, so changing the status-bar preference never leaves the prior
    // line's secondary text attached to the overlay until the next playback tick arrives.
    private var statusBarTranslationText by mutableStateOf("")
    private var statusBarPronunciationText by mutableStateOf("")
    private var statusBarPronunciationWords by mutableStateOf(emptyList<LyricWord>())
    private var statusBarTextAlign by mutableIntStateOf(SettingsManager.DESKTOP_LYRIC_STATUS_ALIGN_LEFT)
    private var statusBarVerticalAlign by mutableIntStateOf(SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_TOP)
    private var currentLinePosition by mutableIntStateOf(SettingsManager.DESKTOP_LYRIC_LINE_POSITION_CENTER)
    /** Tenths of a percent, or -1 to follow the shared lyric unsung opacity (#727). */
    private var unsungOpacityTenths by mutableIntStateOf(-1)
    /** Whether any line of the current lyric set carries pronunciation/translation (#727). */
    private var songHasPronunciation by mutableStateOf(false)
    private var songHasTranslation by mutableStateOf(false)
    private var showRuby by mutableStateOf(true)
    private var lyricFontPath by mutableStateOf("")
    private var lyricFontWeight by mutableIntStateOf(800)
    private var lyricFontItalic by mutableStateOf(false)
    private var wordLiftEnabled by mutableStateOf(true)
    private var compactLayout by mutableStateOf(false)
    private var glowEnabled by mutableStateOf(false)
    private var glowRadiusTenths by mutableStateOf(1000)
    private var outlineEnabled by mutableStateOf(false)
    private var outlineColor by mutableIntStateOf(DesktopLyricSettings.AUTO_OUTLINE)
    /** #815.4 「逐行歌词逐字化」: synthesize word timings for line-timed rows, as on the player page. */
    private var fauxWordTimingEnabled by mutableStateOf(false)
    /** #815 ⑥-③: selected visual style, [DesktopLyricSettings.STYLE_CLASSIC] or a poster-wall scene. */
    private var styleMode by mutableIntStateOf(DesktopLyricSettings.STYLE_CLASSIC)
    /** The line exactly as the bridge delivered it, kept so toggling [fauxWordTimingEnabled] can re-derive it. */
    private var sourceLine: LyricLine? = null

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        clipToPadding = false
        clipChildren = false
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            isForceDarkAllowed = false
        }
        installLifecycleOwnerOn(this)
        composeLifecycleOwner.start()
        addView(
            ComposeView(context).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    isForceDarkAllowed = false
                }
                installLifecycleOwnerOn(this)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent {
                    DesktopLyricContent()
                }
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        )
    }

    /**
     * WindowManager overlays are not attached to an Activity decor tree. Install the owner on
     * the service-created root before it is attached so Compose never tries to resolve state from
     * a bare [android.widget.LinearLayout]. A WindowManager overlay has no Activity decor tree,
     * so it needs the complete set of owners that Compose normally inherits from an Activity.
     */
    fun installLifecycleOwnerOn(root: View) {
        root.setViewTreeLifecycleOwner(composeLifecycleOwner)
        root.setViewTreeViewModelStoreOwner(composeLifecycleOwner)
        root.setViewTreeSavedStateRegistryOwner(composeLifecycleOwner)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // A WindowManager overlay is rooted in the service's LinearLayout rather than an
        // Activity decor view. Compose resolves its recomposer from that root, so setting the
        // owner only on this FrameLayout is not sufficient on every ROM.
        installLifecycleOwnerOn(rootView)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(event: MotionEvent): Boolean =
        windowTouchHandler?.invoke(this, event) ?: true

    override fun onDetachedFromWindow() {
        composeLifecycleOwner.destroy()
        super.onDetachedFromWindow()
    }

    fun setPlaybackActive(isPlaying: Boolean) {
        playbackRunning = isPlaying
    }

    fun applyCompactLayout(compact: Boolean) {
        if (compactLayout == compact) return
        compactLayout = compact
        requestLayout()
    }

    fun setStyle(
        fontScale: Float,
        translationScale: Float,
        opacityPercent: Int,
        textColor: Int,
        statusBarMode: Boolean = false,
        statusBarSecondaryMode: Int = SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_OFF,
        statusBarSecondaryOpacity: Int = 67,
        statusBarMergeSecondary: Boolean = false,
        statusBarTextAlign: Int = SettingsManager.DESKTOP_LYRIC_STATUS_ALIGN_LEFT,
        statusBarVerticalAlign: Int = SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_TOP,
        currentLinePosition: Int = SettingsManager.DESKTOP_LYRIC_LINE_POSITION_CENTER,
        unsungOpacityTenths: Int = -1,
        lyricFontPath: String = "",
        lyricFontWeight: Int = 800,
        lyricFontItalic: Boolean = false,
        wordLiftEnabled: Boolean = true,
        glowEnabled: Boolean = false,
        glowRadiusTenths: Int = 1000,
        outlineEnabled: Boolean = false,
        outlineColor: Int = DesktopLyricSettings.AUTO_OUTLINE,
        backgroundMode: Int = 0,
        backgroundOpacity: Int = 58,
        styleMode: Int = DesktopLyricSettings.STYLE_CLASSIC
    ) {
        val outlineChanged = this.outlineEnabled != outlineEnabled || this.outlineColor != outlineColor
        this.fontScale = fontScale.coerceIn(0.8f, 2.2f)
        this.translationScale = translationScale.coerceIn(0.8f, 2.2f)
        this.opacityPercent = opacityPercent.coerceIn(35, 100)
        this.textColor = textColor
        this.statusBarMode = statusBarMode
        this.statusBarSecondaryMode = statusBarSecondaryMode.coerceIn(0, 2)
        this.statusBarSecondaryOpacity = statusBarSecondaryOpacity.coerceIn(20, 100)
        this.statusBarMergeSecondary = statusBarMergeSecondary
        this.statusBarTextAlign = statusBarTextAlign.coerceIn(0, 2)
        this.statusBarVerticalAlign = statusBarVerticalAlign.coerceIn(0, 2)
        this.currentLinePosition =
            currentLinePosition.coerceIn(0, SettingsManager.DESKTOP_LYRIC_LINE_POSITION_MAIN)
        this.unsungOpacityTenths = unsungOpacityTenths.coerceIn(-1, 1000)
        this.lyricFontPath = lyricFontPath
        this.lyricFontWeight = lyricFontWeight.coerceIn(100, 900)
        this.lyricFontItalic = lyricFontItalic
        this.wordLiftEnabled = wordLiftEnabled
        this.glowEnabled = glowEnabled
        this.glowRadiusTenths = glowRadiusTenths.coerceIn(0, 2000)
        this.outlineEnabled = outlineEnabled
        this.outlineColor = outlineColor
        this.styleMode = styleMode.coerceIn(
            DesktopLyricSettings.STYLE_CLASSIC, DesktopLyricSettings.STYLE_MAX
        )
        if (outlineChanged) refreshCurrentLyricRendering()
        background = when (backgroundMode.coerceIn(0, 2)) {
            1, 2 -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 18f * resources.displayMetrics.density
                val baseColor = if (backgroundMode == 1) AndroidColor.BLACK else AndroidColor.rgb(92, 92, 92)
                val alpha = backgroundOpacity.coerceIn(20, 90) * 255 / 100
                setColor((baseColor and 0x00FFFFFF) or (alpha shl 24))
            }
            else -> null
        }

    }

    fun refreshOutline(enabled: Boolean, color: Int) {
        outlineEnabled = enabled
        outlineColor = color
        refreshCurrentLyricRendering()
    }

    /**
     * #815.4: toggle 「逐行歌词逐字化」 for the overlay. Re-derives the current line from the
     * untouched [sourceLine] so a line-timed row gains (or loses) its synthesized word timings
     * immediately instead of on the next line change. Real word-timed rows are unaffected.
     */
    fun setFauxWordTiming(enabled: Boolean) {
        if (fauxWordTimingEnabled == enabled) return
        fauxWordTimingEnabled = enabled
        sourceLine?.let(::applySourceLine)
    }

    /** Builds [currentLine] from a freshly delivered line, applying faux word timing when enabled. */
    private fun applySourceLine(line: LyricLine) {
        sourceLine = line
        currentLine = if (fauxWordTimingEnabled) line.withPlayerFauxWordTiming() else line
    }

    private fun refreshCurrentLyricRendering() {
        currentLine = currentLine.copy()
        requestLayout()
        postInvalidateOnAnimation()
    }

    fun setLyric(
        text: String,
        pronunciation: String,
        translation: String,
        positionMs: Long,
        lineStartMs: Long,
        lineEndMs: Long?,
        agent: String,
        isTtml: Boolean,
        backgroundText: String,
        backgroundTranslation: String,
        backgroundStartMs: Long?,
        backgroundEndMs: Long?,
        wordTexts: List<String>,
        wordStarts: LongArray,
        wordEnds: LongArray,
        pronunciationWordTexts: List<String>,
        pronunciationWordStarts: LongArray,
        pronunciationWordEnds: LongArray,
        backgroundWordTexts: List<String>,
        backgroundWordStarts: LongArray,
        backgroundWordEnds: LongArray,
        interludeStartMs: Long = -1L,
        interludeEndMs: Long = -1L,
        songHasPronunciation: Boolean = false,
        songHasTranslation: Boolean = false,
        showRuby: Boolean = true,
        hasExplicitRuby: Boolean = false,
        wordRubies: List<String> = emptyList(),
        backgroundWordRubies: List<String> = emptyList(),
        rubySegmentBases: List<String> = emptyList(),
        rubySegmentRubies: List<String> = emptyList(),
        backgroundRubySegmentBases: List<String> = emptyList(),
        backgroundRubySegmentRubies: List<String> = emptyList(),
        backgroundBeforePrimary: Boolean = false,
        backgroundPronunciation: String = "",
        backgroundHasExplicitRuby: Boolean = false,
        sourceLineId: String? = null,
        vocalId: String? = null
    ) {
        this.songHasPronunciation = songHasPronunciation
        this.songHasTranslation = songHasTranslation
        this.showRuby = showRuby
        currentPositionMs = positionMs
        currentInterlude = if (interludeStartMs >= 0L && interludeEndMs > interludeStartMs)
            com.ella.music.ui.player.AppleMusicInterlude(interludeStartMs, interludeEndMs, 0) else null
        val rawWords = buildLyricWords(wordTexts, wordStarts, wordEnds).mapIndexed { index, word ->
            val rubyText = wordRubies.getOrNull(index).orEmpty()
            if (rubyText.isNotBlank()) {
                word.copy(ruby = listOf(LyricRubyPart(rubyText, word.startMs, word.endMs)))
            } else {
                word
            }
        }
        val pronunciationWords = buildLyricWords(
            pronunciationWordTexts,
            pronunciationWordStarts,
            pronunciationWordEnds
        )
        val backgroundWords = buildLyricWords(
            backgroundWordTexts,
            backgroundWordStarts,
            backgroundWordEnds
        ).mapIndexed { index, word ->
            val rubyText = backgroundWordRubies.getOrNull(index).orEmpty()
            if (rubyText.isNotBlank()) {
                word.copy(ruby = listOf(LyricRubyPart(rubyText, word.startMs, word.endMs)))
            } else {
                word
            }
        }
        val inferredStart = sequenceOf(
            lineStartMs.takeIf { it >= 0L },
            rawWords.minOfOrNull { it.startMs },
            pronunciationWords.minOfOrNull { it.startMs },
            backgroundStartMs,
            backgroundWords.minOfOrNull { it.startMs },
            positionMs
        ).filterNotNull().first()
        // #781 三.3: an opening-metadata line's first timed word starts exactly at the line's
        // own timestamp (word.startMs == line.timeMs). A sampled position sitting at — or a
        // hair below — that timestamp left the word at the unsung alpha for its whole window:
        // "the first word stays fully dark". Lead the first word's sweep window by one anchor
        // interval so positions at `line.timeMs - epsilon` already count as inside it;
        // progressive timing over the word's duration is unchanged.
        val words = rawWords.mapIndexed { index, word ->
            if (index == 0 && word.startMs - inferredStart <= OPENING_WORD_LEAD_MS) {
                word.copy(startMs = minOf(word.startMs, inferredStart) - OPENING_WORD_LEAD_MS)
            } else {
                word
            }
        }
        val inferredEnd = sequenceOf(
            lineEndMs,
            words.maxOfOrNull { it.endMs },
            pronunciationWords.maxOfOrNull { it.endMs },
            backgroundEndMs,
            backgroundWords.maxOfOrNull { it.endMs },
            inferredStart + 4_000L
        ).filterNotNull().first().coerceAtLeast(inferredStart + 1L)

        val inferredPronunciation = pronunciation.ifBlank {
            when {
                isLikelyRomanizationSecondary(text, translation) -> translation
                isLikelyRomanizationSecondary(backgroundText.ifBlank { text }, backgroundTranslation) -> {
                    backgroundTranslation
                }
                else -> ""
            }
        }
        val displayTranslation = if (
            pronunciation.isBlank() && isLikelyRomanizationSecondary(text, translation)
        ) "" else translation
        val displayBackgroundTranslation = if (
            pronunciation.isBlank() &&
            isLikelyRomanizationSecondary(backgroundText.ifBlank { text }, backgroundTranslation)
        ) "" else backgroundTranslation

        statusBarTranslationText = displayTranslation.normalizeDesktopStatusBarSecondaryText()
        statusBarPronunciationText = inferredPronunciation.normalizeDesktopStatusBarSecondaryText()
        statusBarPronunciationWords = pronunciationWords

        val rebuiltRubySegments = buildDesktopLyricRubySegments(rubySegmentBases, rubySegmentRubies)
        val rebuiltBackgroundRubySegments = buildDesktopLyricRubySegments(
            backgroundRubySegmentBases,
            backgroundRubySegmentRubies
        )
        val resolvedHasExplicitRuby = hasExplicitRuby ||
            words.any { it.ruby.isNotEmpty() } ||
            rebuiltRubySegments.any { it.ruby.isNotEmpty() }
        val resolvedBackgroundHasExplicitRuby = backgroundHasExplicitRuby ||
            backgroundWords.any { it.ruby.isNotEmpty() } ||
            rebuiltBackgroundRubySegments.any { it.ruby.isNotEmpty() }

        val mainText = text.ifBlank { backgroundText }.ifBlank { "♪" }
        val rebuilt = if (statusBarMode) {
            val useBackgroundAsMain = text.isBlank() && backgroundText.isNotBlank()
            LyricLine(
                timeMs = inferredStart,
                text = mainText,
                words = if (useBackgroundAsMain) backgroundWords else words,
                // The status-bar renderer owns its selected secondary line.  Keeping it out of
                // LyricLine prevents Compose from rendering it twice when the merge preference
                // changes while this lyric is still active.
                translation = null,
                pronunciation = null,
                pronunciationWords = emptyList(),
                isTtml = isTtml,
                endMs = inferredEnd,
                hasExplicitRuby = if (useBackgroundAsMain) resolvedBackgroundHasExplicitRuby else resolvedHasExplicitRuby,
                rubySegments = if (useBackgroundAsMain) rebuiltBackgroundRubySegments else rebuiltRubySegments
            )
        } else {
            val bgVocal = if (backgroundText.isNotBlank()) {
                LyricBackgroundVocal(
                    text = backgroundText,
                    words = backgroundWords,
                    rubySegments = rebuiltBackgroundRubySegments,
                    translation = displayBackgroundTranslation.takeIf { it.isNotBlank() },
                    pronunciation = backgroundPronunciation.takeIf { it.isNotBlank() },
                    startMs = backgroundStartMs ?: inferredStart,
                    endMs = backgroundEndMs ?: inferredEnd,
                    hasExplicitRuby = resolvedBackgroundHasExplicitRuby
                )
            } else null
            LyricLine(
                timeMs = inferredStart,
                text = text,
                words = words,
                translation = displayTranslation,
                pronunciation = inferredPronunciation,
                pronunciationWords = pronunciationWords,
                agent = agent,
                backgroundText = backgroundText,
                backgroundWords = backgroundWords,
                backgroundTranslation = displayBackgroundTranslation,
                backgroundStartMs = backgroundStartMs,
                backgroundEndMs = backgroundEndMs,
                isTtml = isTtml,
                endMs = inferredEnd,
                sourceLineId = sourceLineId,
                vocalId = vocalId,
                hasExplicitRuby = resolvedHasExplicitRuby,
                rubySegments = rebuiltRubySegments,
                backgroundBeforePrimary = backgroundBeforePrimary,
                backgroundVocal = bgVocal
            )
        }
        // #815 ⑥-①: the bridge re-sends the same line every ~250 ms as a position anchor. Only
        // swap the line object when its content actually changed, so the karaoke word tree
        // (identical to the player page's) keeps its measured glyphs and per-word layers across
        // anchors instead of being rebuilt four times a second mid-animation.
        // #815.4: compare against the untouched source line — with faux word timing on, the
        // rendered [currentLine] carries synthesized words the bridge never sent.
        if (rebuilt != sourceLine || statusBarMode != lastSetLyricStatusBarMode) {
            applySourceLine(rebuilt)
            lastSetLyricStatusBarMode = statusBarMode
        }
    }

    private var lastSetLyricStatusBarMode: Boolean? = null

    @Composable
    private fun DesktopLyricContent() {
        val context = LocalContext.current
        // #781 三.1: mirror the player page's reference-motion provider so the overlay and
        // status-bar lyric use the same gentle ~2dp spring word lift (and the reference
        // feather/sustain treatment) instead of the legacy per-word bounce.
        val sustainMotion by remember(context) {
            SettingsManager.getInstance(context).lyricSustainMotion
        }.collectAsState(initial = true)
        val sustainTailMode by remember(context) {
            SettingsManager.getInstance(context).appleMusicLyricsSustainTailMode
        }.collectAsState(initial = SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE)
        val line = currentLine
        val statusBarSecondaryText = when (statusBarSecondaryMode) {
            SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_TRANSLATION -> statusBarTranslationText
            SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_PRONUNCIATION -> statusBarPronunciationText
            else -> ""
        }
        val statusBarSecondaryWords = if (
            statusBarSecondaryMode == SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_PRONUNCIATION
        ) {
            statusBarPronunciationWords
        } else {
            emptyList()
        }
        val position = com.ella.music.ui.player.rememberLyricFramePosition(
            currentPositionMs, playbackRunning, provider = livePositionProvider)
        val waiting = currentInterlude
        val waitingActive by remember(waiting, position) {
            androidx.compose.runtime.derivedStateOf { waiting?.isActiveAt(position.value) == true }
        }
        val fontFamily = remember(lyricFontPath, lyricFontWeight, lyricFontItalic) {
            FontFamily(
                loadAndroidTypeface(
                    fontPath = lyricFontPath,
                    weight = lyricFontWeight,
                    italic = lyricFontItalic,
                    boldFallback = true
                )
            )
        }
        val effectiveAlign = if (statusBarMode) {
            statusBarTextAlign
        } else {
            SettingsManager.PLAYER_LYRIC_ALIGN_CENTER
        }
        val verticalAlignment = when {
            // The floating lyric's current line sits at the configured vertical position inside
            // its fixed-height window. Secondary rows are always reserved on both sides, so the
            // primary text itself never shifts (#727).
            !statusBarMode -> when (currentLinePosition) {
                SettingsManager.DESKTOP_LYRIC_LINE_POSITION_TOP -> Alignment.TopCenter
                SettingsManager.DESKTOP_LYRIC_LINE_POSITION_BOTTOM -> Alignment.BottomCenter
                // DESKTOP_LYRIC_LINE_POSITION_MAIN also keeps the stack centered; the offset
                // computed below then re-centers the primary row itself (#781 一.1).
                else -> Alignment.Center
            }
            statusBarVerticalAlign == SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_CENTER -> Alignment.Center
            statusBarVerticalAlign == SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_BOTTOM -> Alignment.BottomCenter
            else -> Alignment.TopCenter
        }
        // #781 一.1: "main lyric anchor" — with the block centered, the primary row's center
        // still sits `(above - below)/2` away from the window center. Shift the stack by the
        // opposite half so the main lyric row itself lands on the window center even when only
        // one secondary slot exists (e.g. a translation below without a pronunciation row).
        val mainAnchorOffsetPx = if (!statusBarMode &&
            currentLinePosition == SettingsManager.DESKTOP_LYRIC_LINE_POSITION_MAIN) {
            val density = LocalDensity.current
            // Mirror AppleMusicLyricLine's stacked layout: a secondary row measures its
            // declared line-height (Trim.Both) plus the shared 5dp row gap; the
            // background-vocal row adds a 4dp top pad and its translation a 2dp top pad.
            val secondaryRowPx = with(density) {
                (14f * fontScale * translationScale * 1.28f).sp.toPx()
            }
            val rowGapPx = with(density) { AppleMusicLyricSecondaryRowSpacing.toPx() }
            val placement = resolvePronunciationPlacement(line = line, showPronunciation = true)
            val inlineRuby = placement == PronunciationPlacement.INLINE_RUBY
            var aboveSlotPx = if (!inlineRuby &&
                (placement == PronunciationPlacement.SEPARATE_ROW || songHasPronunciation)) {
                secondaryRowPx + rowGapPx
            } else 0f
            var belowSlotPx = if (!line.translation.isNullOrBlank() || songHasTranslation) {
                secondaryRowPx + rowGapPx
            } else 0f
            if (!line.backgroundText.isNullOrBlank() && line.text.isNotBlank()) {
                var bgPx = secondaryRowPx + with(density) { 4.dp.toPx() }
                if (!(line.backgroundVocal?.translation ?: line.backgroundTranslation).isNullOrBlank()) {
                    bgPx += secondaryRowPx + with(density) { 2.dp.toPx() }
                }
                if (line.backgroundBeforePrimary) aboveSlotPx += bgPx else belowSlotPx += bgPx
            }
            (belowSlotPx - aboveSlotPx) / 2f
        } else 0f
        val outline = if (outlineEnabled && !statusBarMode) {
            desktopLyricOutlineColor(textColor, outlineColor)
        } else null
        CompositionLocalProvider(
            LocalLyricTextOutline provides outline,
            LocalReferenceLyricMotion provides sustainMotion,
            LocalLyricSustainTailExtended provides (sustainTailMode != SettingsManager.APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_IMMEDIATE)
        ) {
        Box(
            modifier = Modifier
                .then(
                    if (compactLayout && !statusBarMode) Modifier.wrapContentSize()
                    else Modifier.fillMaxSize()
                )
                .padding(
                    horizontal = if (statusBarMode) 2.dp else 6.dp,
                    vertical = if (statusBarMode) 0.dp else 8.dp
                ),
            contentAlignment = verticalAlignment
        ) {
            if (waiting != null && waitingActive) {
                com.ella.music.ui.player.AppleMusicInterlude(
                    interlude = waiting, positionMs = currentPositionMs, positionState = position,
                    contentColor = Color(textColor).copy(alpha = opacityPercent / 100f),
                    textAlign = when (effectiveAlign) {
                        SettingsManager.PLAYER_LYRIC_ALIGN_RIGHT -> androidx.compose.ui.text.style.TextAlign.End
                        SettingsManager.PLAYER_LYRIC_ALIGN_CENTER -> androidx.compose.ui.text.style.TextAlign.Center
                        else -> androidx.compose.ui.text.style.TextAlign.Start
                    }, touchFeedbackEnabled = false, onSeek = {}, compact = statusBarMode
                )
            } else key(outlineEnabled) {
                // #815 ⑥-③: the three poster-wall scenes (凝彩 / 绘光 / 商籁) render through the
                // shared poster passes. They own their own type collage and glyph motion, so the
                // classic karaoke row (and its word-focus scroll) is not used for them. The
                // status-bar strip is too short for the collage and keeps the classic row.
                val overlayStyle = if (statusBarMode) null else {
                    com.ella.music.ui.poster.PosterOverlayStyle.fromDesktopStyle(styleMode)
                }
                if (overlayStyle != null) {
                    val accentColor = androidx.compose.ui.graphics.Color(textColor)
                    com.ella.music.ui.poster.PosterLyricOverlayLine(
                        style = overlayStyle,
                        line = line,
                        nextLine = null,
                        position = position,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight(lyricFontWeight),
                        fontScale = fontScale,
                        // The poster scenes scale their collage from the viewport; the overlay's
                        // lyric text is slightly smaller than the classic row so the collage's
                        // hero word (1.55x) still fits a 30%-width window.
                        textSizeSp = 24f,
                        contentAlpha = opacityPercent / 100f,
                        accent = accentColor,
                        showBackdrop = true,
                        showPronunciation = true,
                        horizontalPadding = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else AppleMusicSingleLyricLine(
                    line = line,
                    currentPositionMs = currentPositionMs, currentPositionState = position,
                    // In status-bar mode the selected secondary source is rendered by the dedicated
                    // status-bar path below. The normal lyric-line secondary slots stay reserved
                    // for the desktop floating-window renderer.
                    showTranslation = !statusBarMode,
                    showPronunciation = !statusBarMode,
                    showRuby = showRuby && !statusBarMode,
                    fontFamily = fontFamily,
                    fontWeight = FontWeight(lyricFontWeight),
                    fontScale = fontScale,
                    secondaryFontScale = translationScale,
                    primaryTextSizeSp = if (statusBarMode) 12.5f else 24f,
                    secondaryTextSizeSp = if (statusBarMode) 9.5f else 14f,
                    // Same font-independent trimmed metric as the player page: line height must
                    // not grow when a custom typeface draws past its declared ascent (#727).
                    fontPaddingForTallGlyphs = false,
                    lyricTextAlign = effectiveAlign,
                    contentColor = Color(textColor).let { color ->
                        if (opacityPercent >= 100) color else color.copy(alpha = opacityPercent / 100f)
                    },
                    wordLiftEnabled = wordLiftEnabled,
                    primaryOutlineColor = outline,
                    primaryOutlineWidth = 1.25f * resources.displayMetrics.density,
                    primaryGlowColor = if (glowEnabled && !statusBarMode) {
                        Color(textColor).copy(alpha = 0.70f)
                    } else null,
                    primaryGlowRadius = 7f * resources.displayMetrics.density * (glowRadiusTenths / 1000f),
                    // #834: floating lines wrap at the window width again instead of
                    // following the sung word horizontally. The status-bar strip keeps its
                    // single-line marquee, and a compact window still wraps tightly around
                    // its content, so only the normal floating window changes.
                    singleLine = statusBarMode || compactLayout,
                    wordFocusScroll = false,
                    unsungAlpha = unsungOpacityTenths.takeIf { it >= 0 }?.let { it / 1000f },
                    reservePronunciationRow = !statusBarMode && songHasPronunciation,
                    reserveTranslationRow = !statusBarMode && songHasTranslation,
                    forcePronunciationAbove = !statusBarMode,
                    // #781 三.2: the overlay window intercepts every touch itself (window drag
                    // / double-tap controls), so the lyric row has no fraction-scrub path and
                    // can never commit a premature seek mid-gesture.
                    interactive = false,
                    inlineStaticSecondaryText = if (statusBarMode) statusBarSecondaryText else "",
                    inlineStaticSecondaryWords = if (statusBarMode) statusBarSecondaryWords else emptyList(),
                    mergeInlineSecondary = statusBarMode && statusBarMergeSecondary,
                    statusBarMarquee = statusBarMode,
                    secondaryAlpha = if (statusBarMode) statusBarSecondaryOpacity / 100f else 0.74f,
                    modifier = (if (compactLayout && !statusBarMode) {
                        Modifier.wrapContentWidth()
                    } else {
                        Modifier.fillMaxWidth()
                    }).then(
                        if (mainAnchorOffsetPx != 0f) {
                            Modifier.offset { IntOffset(0, mainAnchorOffsetPx.roundToInt()) }
                        } else {
                            Modifier
                        }
                    )
                )
            }
        }
        }
    }

    private fun buildLyricWords(
        texts: List<String>,
        starts: LongArray,
        ends: LongArray
    ): List<LyricWord> = texts.mapIndexedNotNull { index, text ->
        val start = starts.getOrNull(index) ?: return@mapIndexedNotNull null
        val end = ends.getOrNull(index) ?: return@mapIndexedNotNull null
        if (text.isBlank()) return@mapIndexedNotNull null
        // #815 ⑥-①: keep zero-duration units (TTML credit punctuation, begin == end) exactly
        // as the player page does; the shared karaoke renderer reveals them at their timestamp.
        if (end < start) return@mapIndexedNotNull null
        LyricWord(text = text, startMs = start, endMs = end)
    }

}

internal fun isLikelyRomanizationSecondary(primary: String, candidate: String): Boolean {
    val primaryText = primary.takeIf { it.isNotBlank() } ?: return false
    val secondary = candidate.trim().takeIf { it.isNotBlank() } ?: return false
    if (secondary.excludesPronunciationInference()) return false
    if (!primaryText.hasCjkKanaOrHangul()) return false
    if (!secondary.any { it.isLatinLetter() }) return false
    if (secondary.hasCjkKanaOrHangul()) return false
    val useful = secondary.filterNot { it.isWhitespace() }
    if (useful.isEmpty()) return false
    val romanChars = useful.count { it.isLatinLetter() || it in "-'.`·・" }
    return romanChars.toFloat() / useful.length >= 0.82f
}

private fun String.hasCjkKanaOrHangul(): Boolean = any { char ->
    when (Character.UnicodeBlock.of(char)) {
        null -> false
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A,
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B,
        Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS,
        Character.UnicodeBlock.HIRAGANA,
        Character.UnicodeBlock.KATAKANA,
        Character.UnicodeBlock.HANGUL_SYLLABLES,
        Character.UnicodeBlock.HANGUL_JAMO,
        Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO -> true
        else -> false
    }
}

private fun Char.isLatinLetter(): Boolean = this in 'A'..'Z' || this in 'a'..'z'

private class DesktopComposeLifecycleOwner :
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val stateController = SavedStateRegistryController.create(this)
    private var destroyed = false

    override val lifecycle: Lifecycle = registry
    override val viewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry
        get() = stateController.savedStateRegistry

    init {
        stateController.performAttach()
        stateController.performRestore(null)
    }

    fun start() {
        if (destroyed) return
        if (registry.currentState == Lifecycle.State.INITIALIZED) {
            registry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }
        registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        registry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}

/**
 * The lyric parsers normally collapse whitespace, but third-party lyrics can still carry line
 * separators or several secondary fragments.  A status-bar overlay has exactly one visual row,
 * so normalize every fragment before it reaches the inline marquee rather than letting BasicText
 * create an accidental second row.
 */
internal fun String.normalizeDesktopStatusBarSecondaryText(): String =
    trim().replace(Regex("\\s+"), " ")

internal fun desktopLyricOutlineColor(textColor: Int, customColor: Int): Color {
    if (customColor != DesktopLyricSettings.AUTO_OUTLINE) return Color(customColor).copy(alpha = 1f)
    val contrast = if (Color(textColor).luminance() > 0.18f) Color.Black else Color.White
    return contrast.copy(alpha = 0.9f)
}

internal fun buildDesktopLyricRubySegments(
    bases: List<String>,
    rubies: List<String>
): List<LyricRubySegment> {
    if (bases.isEmpty()) return emptyList()
    return bases.mapIndexed { index, base ->
        val rubyText = rubies.getOrNull(index).orEmpty()
        LyricRubySegment(
            baseText = base,
            ruby = if (rubyText.isNotBlank()) listOf(LyricRubyPart(rubyText)) else emptyList()
        )
    }
}
