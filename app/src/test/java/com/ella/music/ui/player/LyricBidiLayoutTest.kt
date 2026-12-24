package com.ella.music.ui.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricBidiLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val fixedWidthMeasurer = object : LyricTextMeasurer {
        override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun =
            MeasuredRun(
                widthPx = text.length * style.fontSizeSp,
                heightPx = style.lineHeightSp,
                baselinePx = style.fontSizeSp,
                isRtl = false
            )
    }

    private fun loadTtml(xml: String) =
        requireNotNull(LyricDocumentLoader.load(xml, LyricSource.InMemory)) {
            "Expected TTML to load"
        }

    @Test
    fun hebrewMixedEnglishMatchesTextLayoutResultAndPreservesAlignmentAndTapTargets() {
        val hebrewMixedEnglishXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="he">
              <body><div>
                <p begin="31s" end="39s">שלום ABC DEF עולם</p>
              </div></body>
            </tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(hebrewMixedEnglishXml)).lines.single()
        val position = mutableLongStateOf(32_000L)
        val fauxState = mutableStateOf(true)
        var latestPlan: VocalLayoutPlan? = null
        var wholeLineLayout: TextLayoutResult? = null
        val wordClicks = mutableListOf<Long>()

        compose.setContent {
            val textMeasurer = rememberTextMeasurer()
            val primarySizeSp = 28f
            val style = LyricRenderStyle(
                primarySizeSp = primarySizeSp,
                secondarySizeSp = 18f,
                fontScale = 1f,
                secondaryFontScale = 1f,
                showRuby = false,
                showPronunciation = false,
                pronunciationAligned = false,
                fauxWordTimingEnabled = fauxState.value,
                rainbowEnabled = false,
                hdrHighlightEnabled = false,
                sharedUnsungOpacity = 36
            )
            val referenceTextStyle = TextStyle(
                fontSize = primarySizeSp.sp,
                lineHeight = (primarySizeSp * 1.18f).sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif,
                textAlign = TextAlign.Start,
                textDirection = TextDirection.Rtl,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
            Box(Modifier.width(420.dp)) {
                AppleMusicLyricLine(
                    line = line,
                    active = true,
                    paused = true,
                    distance = 0,
                    userScrolling = false,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 32_000L,
                    currentPositionState = position,
                    showTranslation = false,
                    showPronunciation = false,
                    pronunciationBelow = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = primarySizeSp,
                    secondaryTextSizeSp = 18f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    renderStyle = style,
                    onClick = {},
                    onDoubleClick = null,
                    onLongClick = {},
                    onWordClick = { wordClicks += it },
                    onLayoutPlan = { plan ->
                        latestPlan = plan
                        wholeLineLayout = textMeasurer.measure(
                            text = line.text,
                            style = referenceTextStyle,
                            layoutDirection = LayoutDirection.Rtl,
                            constraints = Constraints.fixedWidth(plan.totalWidthPx.toInt().coerceAtLeast(1))
                        )
                    },
                    modifier = Modifier.fillMaxWidth().testTag("bidi-row")
                )
            }
        }

        compose.waitForIdle()
        val plan = requireNotNull(latestPlan)
        val reference = requireNotNull(wholeLineLayout)

        val olamBlock = plan.blocks.first { it.text.trim() == "עולם" }
        val abcBlock = plan.blocks.first { it.text.trim() == "ABC" }
        val defBlock = plan.blocks.first { it.text.trim() == "DEF" }
        val shalomBlock = plan.blocks.first { it.text.trim() == "שלום" }

        // Visual left-to-right order in plan: עולם < ABC < DEF < שלום
        assertTrue(olamBlock.bounds.right <= abcBlock.bounds.left + 0.5f)
        assertTrue(abcBlock.bounds.left < defBlock.bounds.left)
        assertTrue(abcBlock.bounds.right <= defBlock.bounds.left + 0.5f)
        assertTrue(defBlock.bounds.right <= shalomBlock.bounds.left + 0.5f)

        // Compare against Compose whole-line TextLayoutResult character boxes.
        val refShalomLeft = reference.getBoundingBox(0).left
        val refAbcLeft = reference.getBoundingBox(line.text.indexOf("ABC")).left
        val refDefLeft = reference.getBoundingBox(line.text.indexOf("DEF")).left
        val refOlamLeft = reference.getBoundingBox(line.text.indexOf("עולם")).left
        assertTrue(refOlamLeft < refAbcLeft && refAbcLeft < refDefLeft && refDefLeft < refShalomLeft)

        // Right-aligned under RTL TextAlign.Start (matches reference line right edge).
        val planRightEdge = plan.blocks.maxOf { it.bounds.right }
        assertTrue(
            "Expected RTL line to align to right edge (${plan.totalWidthPx}), got $planRightEdge",
            planRightEdge >= plan.totalWidthPx - 4f
        )
        assertTrue(reference.getLineRight(0) >= plan.totalWidthPx - 4f)

        // Sweep directions: English sub-runs LTR, Hebrew sub-runs RTL.
        assertFalse(abcBlock.isRtl)
        assertFalse(defBlock.isRtl)
        assertTrue(shalomBlock.isRtl)
        assertTrue(olamBlock.isRtl)

        // Word tap hit-testing for ABC and DEF.
        val abcStartMs = requireNotNull(abcBlock.seekStartMs)
        val defStartMs = requireNotNull(defBlock.seekStartMs)
        assertTrue(abcStartMs < defStartMs)

        val row = compose.onNodeWithTag("bidi-row")
        val rowBounds = row.fetchSemanticsNode().boundsInRoot
        val padPx = with(compose.density) { 2.dp.toPx() }
        val primaryTopInRow = (rowBounds.height - plan.totalHeightPx).coerceAtLeast(0f)

        row.performTouchInput { click(Offset(padPx + abcBlock.bounds.center.x, primaryTopInRow + abcBlock.bounds.center.y)) }
        row.performTouchInput { click(Offset(padPx + defBlock.bounds.center.x, primaryTopInRow + defBlock.bounds.center.y)) }
        compose.waitForIdle()

        assertEquals(listOf(abcStartMs, defStartMs), wordClicks)

        // Also verify faux OFF keeps right-aligned directional layout in LyricLayoutEngine.
        val staticPrepared = prepareVocalForRender(line, VocalRenderConfig(fauxWordTimingEnabled = false))
        val staticPlan = LyricLayoutEngine.layoutVocal(
            prepared = staticPrepared,
            maxWidthPx = plan.totalWidthPx,
            style = LyricRenderStyle(primarySizeSp = 28f, fauxWordTimingEnabled = false),
            measurer = fixedWidthMeasurer
        )
        assertTrue(staticPlan.blocks.maxOf { it.bounds.right } >= plan.totalWidthPx - 2f)
        val staticAbc = staticPlan.blocks.first { it.text.contains("ABC") }
        val staticOlam = staticPlan.blocks.first { it.text.contains("עולם") }
        val staticShalom = staticPlan.blocks.first { it.text.contains("שלום") }
        assertTrue(staticOlam.bounds.right <= staticAbc.bounds.left + 0.5f)
        assertTrue(staticAbc.bounds.right <= staticShalom.bounds.left + 0.5f)
    }

    @Test
    fun arabicMixedEnglishAndDigitsKeepLtrSubrunsInVisualOrder() {
        val mixedLine = LyricLine(
            timeMs = 1_000L,
            endMs = 9_000L,
            text = "مرحبا ABC DEF 2026 عالم"
        )
        val prepared = prepareVocalForRender(mixedLine, VocalRenderConfig(fauxWordTimingEnabled = true))
        val plan = LyricLayoutEngine.layoutVocal(
            prepared = prepared,
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 12f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )

        val aalam = plan.blocks.first { it.text.trim() == "عالم" }
        val digits = plan.blocks.first { it.text.trim() == "2026" }
        val abc = plan.blocks.first { it.text.trim() == "ABC" }
        val def = plan.blocks.first { it.text.trim() == "DEF" }
        val marhaba = plan.blocks.first { it.text.trim() == "مرحبا" }

        // Under UAX #9 W7, EN ('2026') after strong L ('DEF') resolves to L (level 2),
        // so "ABC DEF 2026" is one contiguous LTR run inside the RTL paragraph.
        // Visual left-to-right order: عالم < ABC < DEF < 2026 < مرحبا
        assertTrue(aalam.bounds.right <= abc.bounds.left + 0.5f)
        assertTrue(abc.bounds.right <= def.bounds.left + 0.5f)
        assertTrue(def.bounds.right <= digits.bounds.left + 0.5f)
        assertTrue(digits.bounds.right <= marhaba.bounds.left + 0.5f)

        assertFalse(abc.isRtl)
        assertFalse(def.isRtl)
        assertFalse(digits.isRtl)
        assertTrue(marhaba.isRtl)
        assertTrue(aalam.isRtl)

        val numOnlyLine = LyricLine(timeMs = 1_000L, endMs = 5_000L, text = "مرحبا 2026 عالم")
        val numPlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(numOnlyLine, VocalRenderConfig(fauxWordTimingEnabled = true)),
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 12f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )
        val nAalam = numPlan.blocks.first { it.text.trim() == "عالم" }
        val nDigits = numPlan.blocks.first { it.text.trim() == "2026" }
        val nMarhaba = numPlan.blocks.first { it.text.trim() == "مرحبا" }
        assertTrue(nAalam.bounds.right <= nDigits.bounds.left + 0.5f)
        assertTrue(nDigits.bounds.right <= nMarhaba.bounds.left + 0.5f)
        assertFalse(nDigits.isRtl)
    }

    @Test
    fun ltrParagraphWithEmbeddedHebrewAndArabicKeepsOuterLtrAndReversesInnerRtl() {
        val hebrewEmbedded = LyricLine(timeMs = 1_000L, endMs = 5_000L, text = "Hello שלום עולם World")
        assertFalse(resolveParagraphIsRtl(hebrewEmbedded.text))
        val hePlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(hebrewEmbedded, VocalRenderConfig(fauxWordTimingEnabled = true)),
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 10f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )
        assertEquals(0f, hePlan.blocks.minOf { it.bounds.left }, 0.5f)
        val heHello = hePlan.blocks.first { it.text.trim() == "Hello" }
        val heOlam = hePlan.blocks.first { it.text.trim() == "עולם" }
        val heShalom = hePlan.blocks.first { it.text.trim() == "שלום" }
        val heWorld = hePlan.blocks.first { it.text.trim() == "World" }
        assertTrue(heHello.bounds.right <= heOlam.bounds.left + 0.5f)
        assertTrue(heOlam.bounds.right <= heShalom.bounds.left + 0.5f)
        assertTrue(heShalom.bounds.right <= heWorld.bounds.left + 0.5f)
        assertFalse(heHello.isRtl)
        assertTrue(heOlam.isRtl)
        assertTrue(heShalom.isRtl)
        assertFalse(heWorld.isRtl)

        val arabicEmbedded = LyricLine(timeMs = 1_000L, endMs = 5_000L, text = "Hello مرحبا عالم World")
        assertFalse(resolveParagraphIsRtl(arabicEmbedded.text))
        val arPlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(arabicEmbedded, VocalRenderConfig(fauxWordTimingEnabled = true)),
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 10f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )
        assertEquals(0f, arPlan.blocks.minOf { it.bounds.left }, 0.5f)
        val arHello = arPlan.blocks.first { it.text.trim() == "Hello" }
        val arAalam = arPlan.blocks.first { it.text.trim() == "عالم" }
        val arMarhaba = arPlan.blocks.first { it.text.trim() == "مرحبا" }
        val arWorld = arPlan.blocks.first { it.text.trim() == "World" }
        assertTrue(arHello.bounds.right <= arAalam.bounds.left + 0.5f)
        assertTrue(arAalam.bounds.right <= arMarhaba.bounds.left + 0.5f)
        assertTrue(arMarhaba.bounds.right <= arWorld.bounds.left + 0.5f)
    }

    @Test
    fun mixedRtlPunctuationWrappingAndSingleMixedTimedSegment() {
        // 1. Punctuation / parentheses around LTR run inside RTL line
        val parenLine = LyricLine(timeMs = 1_000L, endMs = 5_000L, text = "שלום (ABC) עולם!")
        val parenPlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(parenLine, VocalRenderConfig(fauxWordTimingEnabled = true)),
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 10f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )
        val pOlam = parenPlan.blocks.first { it.text.contains("עולם") }
        val pAbc = parenPlan.blocks.first { it.text.contains("ABC") }
        val pShalom = parenPlan.blocks.first { it.text.contains("שלום") }
        assertFalse(pAbc.isRtl)
        assertTrue(pOlam.isRtl)
        assertTrue(pShalom.isRtl)
        assertTrue(pOlam.bounds.right <= pAbc.bounds.left + 0.5f)
        assertTrue(pAbc.bounds.right <= pShalom.bounds.left + 0.5f)

        // 2. Narrow-width wrapping into 2 rows keeps RTL alignment and per-row UAX #9 order
        val wrapLine = LyricLine(timeMs = 1_000L, endMs = 6_000L, text = "שלום ABC DEF GHI עולם")
        val wrapPlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(wrapLine, VocalRenderConfig(fauxWordTimingEnabled = true)),
            maxWidthPx = 130f,
            style = LyricRenderStyle(primarySizeSp = 10f, fauxWordTimingEnabled = true),
            measurer = fixedWidthMeasurer
        )
        assertEquals(2, wrapPlan.rows.size)
        assertTrue(wrapPlan.rows.all { it.widthPx <= 130f })
        val row0Blocks = wrapPlan.blocks.filter { it.rowIndex == 0 }
        val row1Blocks = wrapPlan.blocks.filter { it.rowIndex == 1 }
        // Both rows align to the right edge of the RTL container.
        assertEquals(130f, row0Blocks.maxOf { it.bounds.right }, 1f)
        assertEquals(130f, row1Blocks.maxOf { it.bounds.right }, 1f)
        // Row 0 starts with RTL "שלום" on the right and any LTR words on its left in LTR order.
        val r0Shalom = row0Blocks.first { it.text.trim() == "שלום" }
        val r0Ltr = row0Blocks.filter { !it.isRtl && it.text.isNotBlank() }.sortedBy { it.bounds.left }
        assertTrue(r0Ltr.isNotEmpty())
        assertTrue(r0Ltr.last().bounds.right <= r0Shalom.bounds.left + 0.5f)
        assertEquals(r0Ltr.map { it.partIndex }.sorted(), r0Ltr.map { it.partIndex })
        // Row 1 ends with RTL "עולם" on the far left of any preceding LTR words on the same row.
        val r1Olam = row1Blocks.first { it.text.trim() == "עולם" }
        val r1Ltr = row1Blocks.filter { !it.isRtl && it.text.isNotBlank() }.sortedBy { it.bounds.left }
        assertTrue(r1Ltr.isNotEmpty())
        assertTrue(r1Olam.bounds.right <= r1Ltr.first().bounds.left + 0.5f)
        assertEquals(r1Ltr.map { it.partIndex }.sorted(), r1Ltr.map { it.partIndex })

        // 3. Single timed span wrapping mixed RTL + LTR ("שלום ABC")
        val mixedSpanXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="he">
              <body><div>
                <p begin="1s" end="5s"><span begin="1s" end="5s">שלום ABC</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val mixedSpanLine = preparePlaybackLyrics(loadTtml(mixedSpanXml)).lines.single()
        val mixedSpanPrepared = prepareVocalForRender(mixedSpanLine, VocalRenderConfig())
        val mixedSpanPlan = LyricLayoutEngine.layoutVocal(
            prepared = mixedSpanPrepared,
            maxWidthPx = 400f,
            style = LyricRenderStyle(primarySizeSp = 10f),
            measurer = fixedWidthMeasurer
        )
        val spanAbc = mixedSpanPlan.blocks.first { it.text.trim() == "ABC" }
        val spanShalom = mixedSpanPlan.blocks.first { it.text.trim() == "שלום" }
        assertFalse(spanAbc.isRtl)
        assertTrue(spanShalom.isRtl)
        assertTrue(spanAbc.bounds.right <= spanShalom.bounds.left + 0.5f)
        assertEquals(1_000L, spanAbc.seekStartMs)
        assertEquals(1_000L, spanShalom.seekStartMs)

        val sweep = LyricLayoutEngine.buildSweepPlan(mixedSpanPlan)
        val shalomIdx = mixedSpanPlan.blocks.indexOf(spanShalom)
        val abcIdx = mixedSpanPlan.blocks.indexOf(spanAbc)
        val shalomSeg = sweep.body.segments.first { it.blockIndex == shalomIdx }
        val abcSeg = sweep.body.segments.first { it.blockIndex == abcIdx }
        assertTrue(shalomSeg.fromMs < abcSeg.fromMs)
        assertEquals(1_000.0, shalomSeg.fromMs, 0.1)
        assertEquals(5_000.0, abcSeg.untilMs, 0.1)
    }

    @Test
    fun wordFocusScrollMirrorsForRtlSingleLine() {
        val spec = LyricWordFocusScrollSpec(
            viewportWidthPx = 200f,
            contentWidthPx = 500f,
            wordLeftsPx = floatArrayOf(400f, 280f, 140f, 0f),
            wordWidthsPx = floatArrayOf(100f, 120f, 140f, 140f),
            spans = listOf(
                WordFocusSpan(0L, 1_000L),
                WordFocusSpan(1_000L, 2_000L),
                WordFocusSpan(2_000L, 3_000L),
                WordFocusSpan(3_000L, 4_000L)
            ),
            lineStartMs = 0L,
            lineEndMs = 4_000L,
            isRtl = true
        )

        // First word at right edge starts at offset 0.
        assertEquals(0f, LyricWordFocusScroll.targetOffsetPx(spec, 0L), 0.01f)
        assertEquals(0f, LyricWordFocusScroll.targetOffsetPx(spec, 500L), 0.01f)

        // Progresses monotonically toward overflow (300f) as sung words move leftward.
        val atWord1 = LyricWordFocusScroll.targetOffsetPx(spec, 1_500L)
        val atWord2 = LyricWordFocusScroll.targetOffsetPx(spec, 2_500L)
        val atWord3Mid = LyricWordFocusScroll.targetOffsetPx(spec, 3_500L)
        val atWord3End = LyricWordFocusScroll.targetOffsetPx(spec, 4_000L)

        assertTrue("Expected positive offset once past hold anchor, got $atWord1", atWord1 > 0f)
        assertTrue("Expected monotonic increase: $atWord1 <= $atWord2", atWord2 > atWord1)
        assertTrue("Expected monotonic increase: $atWord2 <= $atWord3Mid", atWord3Mid >= atWord2)
        assertEquals(300f, atWord3End, 0.01f)

        // Untimed fallback also holds initially and clamps to overflow at lineEndMs.
        val untimedSpec = spec.copy(
            wordLeftsPx = FloatArray(0),
            wordWidthsPx = FloatArray(0),
            spans = emptyList()
        )
        assertEquals(0f, LyricWordFocusScroll.targetOffsetPx(untimedSpec, 0L), 0.01f)
        assertEquals(300f, LyricWordFocusScroll.targetOffsetPx(untimedSpec, 4_000L), 0.01f)
    }
}
