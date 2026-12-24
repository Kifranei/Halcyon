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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.web.buildWebLyricsV2Json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class VocalRenderPipelineInvariantTest {

    @get:Rule
    val compose = createComposeRule()

    private val fixedMeasurer = object : LyricTextMeasurer {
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

    private fun assertSegmentCoverageInvariant(prepared: PreparedVocalRenderModel) {
        val segments = prepared.segments
        if (prepared.text.isEmpty()) {
            assertTrue(segments.isEmpty())
            return
        }
        assertTrue("Non-empty text must have at least one segment", segments.isNotEmpty())
        assertEquals(0, segments.first().from)
        assertEquals(prepared.text.length, segments.last().until)
        for (i in segments.indices) {
            val seg = segments[i]
            assertTrue("Segment $i must satisfy from < until: $seg", seg.from < seg.until)
            assertEquals(prepared.text.substring(seg.from, seg.until), seg.text)
            if (i > 0) {
                assertEquals(
                    "Contiguous coverage broken between ${segments[i - 1]} and $seg",
                    segments[i - 1].until,
                    seg.from
                )
            }
        }
        assertEquals(prepared.text, segments.joinToString("") { it.text })
    }

    @Test
    fun overlappingWordsWithStaticGapAndInlinePronunciationAcrossAllSwitches() {
        val inlineRomanTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="zh">
              <body><div>
                <p begin="1s" end="10s">
                  <span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span>
                  <span ttm:role="x-roman"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val metadataRomanTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
              <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                <transliterations><transliteration xml:lang="zh-Latn">
                  <text for="L1"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></text>
                </transliteration></transliterations>
              </iTunesMetadata></metadata></head>
              <body><div>
                <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        for (xml in listOf(inlineRomanTtml, metadataRomanTtml)) {
            val line = preparePlaybackLyrics(loadTtml(xml)).lines.single()
            assertEquals("甲中乙", line.text)
            assertTrue(line.hasAuthoredBodyTiming)

            for (alignPron in listOf(false, true)) {
                for (faux in listOf(false, true)) {
                    val config = VocalRenderConfig(
                        fauxWordTimingEnabled = faux,
                        showRuby = true,
                        showPronunciation = true,
                        alignPronunciation = alignPron
                    )
                    val prepared = prepareVocalForRender(line, config)
                    assertSegmentCoverageInvariant(prepared)
                    assertEquals(3, prepared.segments.size)

                    val midSeg = prepared.segments[1]
                    assertEquals("中", midSeg.text)
                    assertEquals(SegmentTiming.Static, midSeg.timing)
                    assertNull(midSeg.seekStartMs)
                    assertTrue(midSeg.inlinePronRuns.isEmpty())

                    val style = LyricRenderStyle(
                        primarySizeSp = 20f,
                        fontScale = 1f,
                        showPronunciation = true,
                        pronunciationAligned = alignPron,
                        fauxWordTimingEnabled = faux
                    )
                    val layout = LyricLayoutEngine.layoutVocal(
                        prepared = prepared,
                        maxWidthPx = 400f,
                        style = style,
                        measurer = fixedMeasurer
                    )
                    val sweep = LyricLayoutEngine.buildSweepPlan(layout)
                    assertEquals("甲中乙", layout.blocks.joinToString("") { it.text })
                    assertEquals(2, sweep.body.segments.size)
                    assertEquals(1, sweep.body.staticBounds.size)

                    if (alignPron) {
                        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
                        assertEquals(listOf("jia"), prepared.segments[0].inlinePronRuns.map { it.text })
                        assertEquals(emptyList<String>(), prepared.segments[1].inlinePronRuns.map { it.text })
                        assertEquals(listOf("yi"), prepared.segments[2].inlinePronRuns.map { it.text })
                        assertTrue(layout.pronunciationInlineAligned)

                        val targets = layout.wordTargets
                        assertEquals(2, targets.size)
                        assertEquals(0, targets[0].partIndex)
                        assertEquals(1_000L, targets[0].startMs)
                        assertEquals(2, targets[1].partIndex)
                        assertEquals(5_000L, targets[1].startMs)
                        assertTrue("Static gap '中' must have no hit target", targets.none { it.partIndex == 1 })

                        val yiCenter = targets[1].bounds.center
                        val hitMs = targets.firstOrNull { yiCenter in it.bounds }?.startMs
                        assertEquals(5_000L, hitMs)
                    } else {
                        assertTrue(prepared.pronunciation is PreparedPronunciation.SeparateRow)
                    }
                }
            }
        }
    }

    @Test
    fun overlappingWordsRenderAllThreeCharsInComposeAndWordTapSeeksOnlyOnTimedWords() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xml:lang="zh">
              <body><div>
                <p begin="1s" end="10s">
                  <span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span>
                  <span ttm:role="x-roman"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        val position = mutableLongStateOf(2_000L)
        val alignPronState = mutableStateOf(false)
        val fauxState = mutableStateOf(false)
        var latestPlan: VocalLayoutPlan? = null
        var lineClicks = 0
        val wordClicks = mutableListOf<Long>()

        compose.setContent {
            val alignPron = alignPronState.value
            val faux = fauxState.value
            val style = LyricRenderStyle(
                primarySizeSp = 28f,
                secondarySizeSp = 18f,
                fontScale = 1f,
                secondaryFontScale = 1f,
                showRuby = true,
                showPronunciation = true,
                pronunciationAligned = alignPron,
                fauxWordTimingEnabled = faux,
                rainbowEnabled = false,
                hdrHighlightEnabled = false,
                sharedUnsungOpacity = 36
            )
            Box(Modifier.width(420.dp)) {
                AppleMusicLyricLine(
                    line = line,
                    active = true,
                    paused = true,
                    distance = 0,
                    userScrolling = false,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 2_000L,
                    currentPositionState = position,
                    showTranslation = false,
                    showPronunciation = true,
                    pronunciationBelow = false,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = 28f,
                    secondaryTextSizeSp = 18f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = false,
                    renderStyle = style,
                    onClick = { lineClicks++ },
                    onDoubleClick = null,
                    onLongClick = {},
                    onWordClick = { wordClicks += it },
                    onLayoutPlan = { latestPlan = it },
                    modifier = Modifier.fillMaxWidth().testTag("static-gap-row")
                )
            }
        }

        for (alignPron in listOf(false, true)) {
            for (faux in listOf(false, true)) {
                compose.runOnIdle {
                    wordClicks.clear()
                    lineClicks = 0
                    alignPronState.value = alignPron
                    fauxState.value = faux
                }
                compose.waitForIdle()
                val plan = requireNotNull(latestPlan)
                assertEquals("甲中乙", plan.blocks.joinToString("") { it.text })
                assertEquals(2, plan.wordTargets.size)
                assertEquals(1_000L, plan.wordTargets[0].startMs)
                assertEquals(5_000L, plan.wordTargets[1].startMs)

                val row = compose.onNodeWithTag("static-gap-row")
                val rowBounds = row.fetchSemanticsNode().boundsInRoot
                val padPx = with(compose.density) { 2.dp.toPx() }
                val primaryTopInRow = (rowBounds.height - plan.totalHeightPx).coerceAtLeast(0f)
                val yiCenter = plan.wordTargets[1].bounds.center
                val midBlock = plan.blocks[1]

                // Tap "乙" -> 5000ms
                row.performTouchInput { click(Offset(padPx + yiCenter.x, primaryTopInRow + yiCenter.y)) }
                // Tap static "中" -> falls back to line click
                row.performTouchInput { click(Offset(padPx + midBlock.bounds.center.x, primaryTopInRow + midBlock.bounds.center.y)) }
                compose.waitForIdle()

                assertEquals("Expected word click on '乙' for align=$alignPron faux=$faux", listOf(5_000L), wordClicks)
                assertEquals("Expected line fallback on static '中' for align=$alignPron faux=$faux", 1, lineClicks)
            }
        }
    }

    @Test
    fun statusBarMergedAndSeparatedAndBlankLinesRenderWithoutCrashOrCoverageMismatch() {
        val blankLine = LyricLine(timeMs = 1_000L, endMs = 3_000L, text = "   ")
        val timedLine = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "星空",
            parts = listOf(
                TimedTextPart(0, 1, "星", 1_000L, 2_500L, 1_000L, 2_500L),
                TimedTextPart(1, 2, "空", 2_500L, 4_000L, 2_500L, 4_000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(text = "xing kong")
        )
        val style = LyricRenderStyle(
            primarySizeSp = 18f,
            secondarySizeSp = 14f,
            fontScale = 1f,
            secondaryFontScale = 1f,
            showPronunciation = true,
            rainbowEnabled = false,
            hdrHighlightEnabled = false,
            sharedUnsungOpacity = 36
        )
        val mergeState = mutableStateOf(true)
        val lineState = mutableStateOf(timedLine)
        val inlineSecState = mutableStateOf("xing kong")
        compose.setContent {
            Box(Modifier.width(360.dp)) {
                AppleMusicLyricLine(
                    line = lineState.value,
                    active = true,
                    paused = false,
                    distance = 0,
                    userScrolling = false,
                    nonCurrentLineBlurEnabled = false,
                    currentPositionMs = 2_000L,
                    showTranslation = false,
                    showPronunciation = false,
                    pronunciationBelow = true,
                    fontFamily = FontFamily.SansSerif,
                    translationFontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    secondaryFontScale = 1f,
                    primaryTextSizeSp = 18f,
                    secondaryTextSizeSp = 14f,
                    defaultTextAlign = TextAlign.Start,
                    contentColor = Color.White,
                    wordLiftEnabled = true,
                    singleLine = true,
                    inlineStaticSecondaryText = inlineSecState.value,
                    inlineStaticSecondaryIsPronunciation = true,
                    mergeInlineSecondary = mergeState.value,
                    renderStyle = style,
                    onClick = {},
                    onDoubleClick = null,
                    onLongClick = {}
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("xing kong", substring = true).assertIsDisplayed()
        compose.runOnIdle { mergeState.value = false }
        compose.waitForIdle()
        compose.onNodeWithText("xing kong").assertIsDisplayed()
        compose.runOnIdle {
            inlineSecState.value = ""
            lineState.value = blankLine
        }
        compose.waitForIdle()
        compose.onNodeWithText("♪").assertIsDisplayed()
    }

    @Test
    fun endOnlyWordSpansPreserveRealBoundsAcrossOppositeFauxTogglesAndWebV2() {
        val endOnlyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="1s" end="10s"><span end="3s">星</span><span end="8s">空</span>下</p>
            <p begin="11s" end="20s"><span begin="11s" end="13s">星</span><span end="18s">空</span>下</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = loadTtml(endOnlyXml)
        val lines = preparePlaybackLyrics(loaded).lines
        assertEquals(2, lines.size)

        lines.forEach { line ->
            assertTrue("Line '${line.text}' must preserve hasAuthoredBodyTiming=true", line.hasAuthoredBodyTiming)
        }

        // Line 1 (main faux OFF vs desktop faux ON) must keep 1-3s, 3-8s, 8-10s in both toggles.
        val line1 = lines[0]
        for (faux in listOf(false, true)) {
            val prepared = prepareVocalForRender(line1, VocalRenderConfig(fauxWordTimingEnabled = faux))
            assertSegmentCoverageInvariant(prepared)
            assertEquals(listOf("星", "空", "下"), prepared.segments.map { it.text })
            assertEquals(
                listOf(
                    SegmentTiming.Timed(1_000L, 3_000L),
                    SegmentTiming.Timed(3_000L, 8_000L),
                    SegmentTiming.Timed(8_000L, 10_000L)
                ),
                prepared.segments.map { it.timing }
            )
            val layout = LyricLayoutEngine.layoutVocal(
                prepared,
                400f,
                LyricRenderStyle(fauxWordTimingEnabled = faux),
                fixedMeasurer
            )
            val lastTarget = layout.wordTargets.last()
            assertEquals(2, lastTarget.partIndex)
            assertEquals(8_000L, lastTarget.startMs)
        }

        // Line 2 also keeps 11-13s, 13-18s, 18-20s in both toggles.
        val line2 = lines[1]
        for (faux in listOf(false, true)) {
            val prepared = prepareVocalForRender(line2, VocalRenderConfig(fauxWordTimingEnabled = faux))
            assertEquals(
                listOf(
                    SegmentTiming.Timed(11_000L, 13_000L),
                    SegmentTiming.Timed(13_000L, 18_000L),
                    SegmentTiming.Timed(18_000L, 20_000L)
                ),
                prepared.segments.map { it.timing }
            )
        }

        // Web v2 JSON matches exact times and sourceStartMs = null on line 1.
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document)).jsonObject
        val v2Lines = json["lines"]!!.jsonArray.map { it.jsonObject }
        val v2Words1 = v2Lines[0]["words"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("星", "空", "下"), v2Words1.map { it["text"]!!.jsonPrimitive.content })
        assertEquals(listOf(1_000, 3_000, 8_000), v2Words1.map { it["startMs"]!!.jsonPrimitive.int })
        assertEquals(listOf(3_000, 8_000, 10_000), v2Words1.map { it["endMs"]!!.jsonPrimitive.int })
        assertTrue(v2Words1.all { it["sourceStartMs"] == JsonNull })
    }

    @Test
    fun leadingPunctuationAndFauxSplitTextInvariantsHoldForAllEdgeStrings() {
        val quotedXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="31s" end="40s">「春风江南」</p>
            </div></body></tt>
        """.trimIndent()
        val quotedLine = preparePlaybackLyrics(loadTtml(quotedXml)).lines.single()
        assertFalse(quotedLine.hasAuthoredBodyTiming)
        val quotedFaux = prepareVocalForRender(quotedLine, VocalRenderConfig(fauxWordTimingEnabled = true))
        assertSegmentCoverageInvariant(quotedFaux)
        assertTrue(quotedFaux.segments.size >= 4)
        assertTrue(quotedFaux.segments.all { it.seekStartMs == (it.timing as SegmentTiming.Timed).startMs })

        val edgeTexts = listOf(
            "「春风江南」",
            "  Hello,  world! ",
            "「Hello」 世界! ",
            "don't stop",
            "cafe\u0301 音楽",
            "مرحبا بالعالم",
            "哈哈哈哈",
            "..."
        )
        for (text in edgeTexts) {
            val line = LyricLine(timeMs = 1_000L, endMs = 5_000L, text = text)
            for (faux in listOf(false, true)) {
                val prepared = prepareVocalForRender(line, VocalRenderConfig(fauxWordTimingEnabled = faux))
                assertSegmentCoverageInvariant(prepared)
                if (faux && prepared.isBodyKaraoke) {
                    prepared.segments.forEach { seg ->
                        val timed = seg.timing as SegmentTiming.Timed
                        assertEquals(timed.startMs, seg.seekStartMs)
                    }
                } else {
                    assertTrue(prepared.segments.all { it.seekStartMs == null })
                }
            }
        }
    }

    @Test
    fun singleWholeLineSpanStaysSingleTimedWordWhileExplicitItunesTimingLineIsLineTimed() {
        val singleSpanXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="1s" end="8s"><span begin="1s" end="8s">春风又绿江南岸</span></p>
            </div></body></tt>
        """.trimIndent()
        val singleSpanLine = preparePlaybackLyrics(loadTtml(singleSpanXml)).lines.single()
        assertTrue(singleSpanLine.hasAuthoredBodyTiming)
        for (faux in listOf(false, true)) {
            val prepared = prepareVocalForRender(singleSpanLine, VocalRenderConfig(fauxWordTimingEnabled = faux))
            assertSegmentCoverageInvariant(prepared)
            assertEquals(1, prepared.segments.size)
            assertEquals(SegmentTiming.Timed(1_000L, 8_000L), prepared.segments.single().timing)
            assertEquals(1_000L, prepared.segments.single().seekStartMs)
        }

        val explicitLineTimingXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line" xml:lang="zh"><body><div>
            <p begin="1s" end="8s"><span begin="1s" end="4s">春风</span><span begin="4s" end="8s">又绿</span></p>
            </div></body></tt>
        """.trimIndent()
        val explicitLine = preparePlaybackLyrics(loadTtml(explicitLineTimingXml)).lines.single()
        assertFalse(explicitLine.hasAuthoredBodyTiming)
        val prepOff = prepareVocalForRender(explicitLine, VocalRenderConfig(fauxWordTimingEnabled = false))
        assertFalse(prepOff.isBodyKaraoke)
        assertEquals(1, prepOff.segments.size)
        assertEquals(SegmentTiming.Static, prepOff.segments.single().timing)

        val prepOn = prepareVocalForRender(explicitLine, VocalRenderConfig(fauxWordTimingEnabled = true))
        assertTrue(prepOn.isBodyKaraoke)
        assertEquals(4, prepOn.segments.size)
        assertEquals(listOf("春", "风", "又", "绿"), prepOn.segments.map { it.text })
    }

    @Test
    fun untimedPronunciationFallsBackToSeparateRowAndDualLayerRubyCoexistsWithInlinePronunciation() {
        val untimedLine = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "風が変わっても",
            parts = listOf(
                TimedTextPart(0, 1, "風", 1_000L, 2_000L, 1_000L, 2_000L),
                TimedTextPart(1, 7, "が変わっても", 2_000L, 4_000L, 2_000L, 4_000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(text = "かぜがかわっても")
        )
        for (faux in listOf(false, true)) {
            val prep = prepareVocalForRender(
                untimedLine,
                VocalRenderConfig(fauxWordTimingEnabled = faux, showPronunciation = true, alignPronunciation = true)
            )
            assertEquals(2, prep.segments.size)
            assertTrue(prep.segments.all { it.inlinePronRuns.isEmpty() })
            val sep = prep.pronunciation as PreparedPronunciation.SeparateRow
            assertEquals(faux && untimedLine.hasTiming, sep.followBodyProgress)
        }

        // Dual-layer Ruby + timed multi-syllable inline pronunciation
        val dualLayerLine = LyricLine(
            timeMs = 1_000L,
            endMs = 2_200L,
            text = "生命",
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 2,
                    text = "生命",
                    sourceStartMs = 1_000L,
                    sourceEndMs = 2_200L,
                    startMs = 1_000L,
                    endMs = 2_200L,
                    ruby = listOf(
                        LyricRubyPart("い", 1_000L, 1_400L),
                        LyricRubyPart("の", 1_400L, 1_800L),
                        LyricRubyPart("ち", 1_800L, 2_200L)
                    )
                )
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "i no chi",
                parts = listOf(
                    TimedTextPart(0, 1, "i", 1_000L, 1_400L, 1_000L, 1_400L),
                    TimedTextPart(2, 4, "no", 1_400L, 1_800L, 1_400L, 1_800L),
                    TimedTextPart(5, 8, "chi", 1_800L, 2_200L, 1_800L, 2_200L)
                )
            )
        )
        val dualPrepared = prepareVocalForRender(
            dualLayerLine,
            VocalRenderConfig(showRuby = true, showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(dualPrepared.pronunciation is PreparedPronunciation.Inline)
        val seg = dualPrepared.segments.single()
        assertEquals(listOf("い", "の", "ち"), seg.rubyRuns.map { it.text })
        assertEquals(listOf("i", "no", "chi"), seg.inlinePronRuns.map { it.text })
    }

    @Test
    fun crossSwitchAndWrappingInvariantsAcrossCoreRegressionFixtures() {
        val mixedUntimedAndRubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xml:lang="zh"><body><div>
            <p begin="1s" end="8s">前<span begin="2s" end="4s">甲</span>中<span begin="5s" end="7s">乙</span>后</p>
            <p begin="9s" end="17s"><span begin="9s" end="12s">Hello</span> <span begin="12s" end="16s">world</span>!</p>
            <p begin="18s" end="24s"><span begin="18s" end="23s" tts:ruby="container"><span tts:ruby="base">今日</span><span tts:ruby="text" begin="18s" end="18s">きょ</span><span tts:ruby="text" begin="22s" end="23s">う</span></span><span begin="23s" end="24s">へ</span></p>
            </div></body></tt>
        """.trimIndent()
        val overwideWrapXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xml:lang="zh"><body><div>
            <p begin="1s" end="9s"><span begin="1s" end="8s">一二三四五六七八九十甲乙丙丁戊己庚辛壬癸终点</span><span begin="8s" end="9s">。</span></p>
            <p begin="10s" end="18s"><span begin="10s" end="14s">一二三四五六七八九十</span><span begin="14s" end="18s">甲乙丙丁戊己庚辛壬癸终点。</span></p>
            <p begin="19s" end="25s"><span begin="19s" end="24s" tts:ruby="container"><span tts:ruby="base">明日</span><span tts:ruby="text">あした</span></span><span begin="24s" end="25s">へ</span></p>
            <p begin="26s" end="35s"><span begin="26s" end="34s">one two three four five six seven eight nine ten eleven twelve</span><span begin="34s" end="35s">!</span></p>
            </div></body></tt>
        """.trimIndent()
        val staticGapXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:tts="http://www.w3.org/ns/ttml#styling" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><transliterations><transliteration xml:lang="zh-Latn"><text for="L1"><span begin="1s" end="7s">jia</span><span begin="5s" end="10s">yi</span></text></transliteration></transliterations></iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="7s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            <p begin="31s" end="40s"><span begin="31s" end="40s">第一二三四五六七八九十甲乙丙丁戊己庚辛壬癸终点</span></p>
            </div></body></tt>
        """.trimIndent()
        val endOnlySpansXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="1s" end="10s"><span end="3s">星</span><span end="8s">空</span>下</p>
            <p begin="11s" end="20s"><span begin="11s" end="13s">星</span><span end="18s">空</span>下</p>
            </div></body></tt>
        """.trimIndent()
        val quotedAndAlignedXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:tts="http://www.w3.org/ns/ttml#styling" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><transliterations><transliteration xml:lang="zh-Latn"><text for="L1"><span begin="1s" end="4s">chun</span> <span begin="4s" end="7s">feng</span> <span begin="7s" end="10s">jiang</span></text></transliteration></transliterations></iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="4s">春</span> <span begin="4s" end="7s">风</span> <span begin="7s" end="10s">江</span></p>
            <p begin="31s" end="40s">「春风江南」</p>
            </div></body></tt>
        """.trimIndent()

        val allLines = listOf(staticGapXml, endOnlySpansXml, quotedAndAlignedXml, mixedUntimedAndRubyXml, overwideWrapXml)
            .flatMap { preparePlaybackLyrics(loadTtml(it)).lines }

        for (line in allLines) {
            val expectedText = line.text.replace("\r", "").replace("\n", "")
            for (faux in listOf(false, true)) {
                for (showRuby in listOf(false, true)) {
                    for (showPron in listOf(false, true)) {
                        for (alignPron in listOf(false, true)) {
                            val config = VocalRenderConfig(
                                fauxWordTimingEnabled = faux,
                                showRuby = showRuby,
                                showPronunciation = showPron,
                                alignPronunciation = alignPron
                            )
                            val prepared = prepareVocalForRender(line, config)
                            assertSegmentCoverageInvariant(prepared)

                            for (width in listOf(80f, 500f)) {
                                val style = LyricRenderStyle(
                                    primarySizeSp = 12f,
                                    fontScale = 1f,
                                    showRuby = showRuby,
                                    showPronunciation = showPron,
                                    pronunciationAligned = alignPron,
                                    fauxWordTimingEnabled = faux
                                )
                                val plan = LyricLayoutEngine.layoutVocal(
                                    prepared = prepared,
                                    maxWidthPx = width,
                                    style = style,
                                    measurer = fixedMeasurer
                                )
                                assertEquals(
                                    "Layout blocks must concatenate to exact text for '${line.text}' (width=$width)",
                                    expectedText,
                                    plan.blocks.joinToString("") { it.text }
                                )
                                plan.blocks.forEach { block ->
                                    val srcSeg = prepared.segments[block.partIndex]
                                    assertEquals(srcSeg.seekStartMs, block.seekStartMs)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
