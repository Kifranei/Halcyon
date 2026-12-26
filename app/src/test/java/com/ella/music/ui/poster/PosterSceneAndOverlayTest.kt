package com.ella.music.ui.poster

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.lyrics.timeline.resolveLineHoldPolicy
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.player.PublishedPlaybackLyrics
import com.ella.music.player.desktopLyricOutlineColor
import com.ella.music.ui.player.LyricDisplayIndex
import com.ella.music.ui.player.SegmentTiming
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.player.interludes
import com.ella.music.ui.poster.lyric.core.PosterCoreCounters
import com.ella.music.ui.poster.lyric.core.PosterStageInsets
import com.ella.music.ui.poster.lyric.core.PosterSurfaceMode
import com.ella.music.ui.poster.lyric.core.PosterTrackQueue
import com.ella.music.ui.poster.lyric.core.PosterTrackSlot
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.PreparedColorFieldShot
import com.ella.music.ui.poster.lyric.core.buildPosterTrackWindow
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.compute2DRotatedLineViewport
import com.ella.music.ui.poster.lyric.core.drawLitTextRun
import com.ella.music.ui.poster.lyric.core.drawPosterSeparatePronunciation
import com.ella.music.ui.poster.lyric.core.drawPosterWordBlock
import com.ella.music.ui.poster.lyric.core.fitPosterText
import com.ella.music.ui.poster.lyric.core.posterCollagePages
import com.ella.music.ui.poster.lyric.core.posterEffectiveOpacity
import com.ella.music.ui.poster.lyric.core.posterHorizontalCameraOffset
import com.ella.music.ui.poster.lyric.core.posterTypeLayout
import com.ella.music.ui.poster.lyric.core.prepareColorFieldShots
import com.ella.music.ui.poster.lyric.core.resolvePosterQueueAndOverlap
import com.ella.music.ui.poster.lyric.core.selectCollagePage
import com.ella.music.ui.poster.lyric.core.selectColorFieldShot
import com.ella.music.ui.poster.lyric.hud.PosterBottomCompanionHud
import com.ella.music.ui.poster.lyric.scenes.computeClockWorldCameraX
import com.ella.music.ui.poster.lyric.scenes.computeOrbitLayout
import com.ella.music.ui.poster.lyric.scenes.drawColorFieldForeground
import com.ella.music.ui.poster.lyric.scenes.drawGlowForeground
import com.ella.music.ui.poster.lyric.scenes.drawSonnetForeground
import com.ella.music.ui.poster.lyric.scenes.resolvePosterFlowTextSizes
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w840dp-h480dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PosterSceneAndOverlayTest {

    @get:Rule
    val compose = createComposeRule()

    private fun testPaint(sizePx: Float = 64f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    @Test
    fun posterFlowTextSizesScaleLinearlyWithoutFontScaleSquared() {
        val s1 = resolvePosterFlowTextSizes(viewportHeightDp = 800f, fontScale = 1.0f)
        val s15 = resolvePosterFlowTextSizes(viewportHeightDp = 800f, fontScale = 1.5f)
        val s2 = resolvePosterFlowTextSizes(viewportHeightDp = 800f, fontScale = 2.0f)

        // Base sizes passed to AppleMusicLyricLine must NOT pre-multiply fontScale,
        // because AppleMusicLyricLine already multiplies primaryTextSizeSp/secondaryTextSizeSp by fontScale.
        assertEquals(s1.basePrimarySp, s15.basePrimarySp, 0.001f)
        assertEquals(s1.basePrimarySp, s2.basePrimarySp, 0.001f)
        assertEquals(s1.baseNeighbourSp, s2.baseNeighbourSp, 0.001f)
        assertEquals(s1.baseSecondarySp, s2.baseSecondarySp, 0.001f)

        // backgroundTextSizeSp IS used directly without AppleMusicLyricLine re-multiplying fontScale,
        // so it must scale linearly with fontScale (2x, never 4x).
        assertEquals(s1.backgroundTextSizeSp * 1.5f, s15.backgroundTextSizeSp, 0.001f)
        assertEquals(s1.backgroundTextSizeSp * 2.0f, s2.backgroundTextSizeSp, 0.001f)
    }

    @Test
    fun posterQueueAndOverlapRespectsHoldPolicyAcrossZeroDefaultAndInfiniteHold() {
        val lines = listOf(
            LyricLine(1000L, "First primary", endMs = 2000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(1100L, "(Bg 1)", endMs = 1900L, id = "b1", groupId = "g1", role = VocalRole.BACKGROUND),
            LyricLine(4000L, "Second primary", endMs = 6000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY),
            LyricLine(6500L, "(Solo bg)", endMs = 8000L, id = "b2", groupId = "g3", role = VocalRole.BACKGROUND)
        )

        // At 2500ms (500ms after line 0 ended):
        // - holdMs = 0: line 0 is no longer illuminated
        // - holdMs = 800: line 0 stays illuminated until 2800ms
        // - holdMs = -1: line 0 stays illuminated until line 2 visualStart (3600ms)
        val hold0 = resolvePosterQueueAndOverlap(lines, positionMs = 2500L, holdMs = 0)
        assertTrue(0 !in hold0.displayState.illuminatedIndices)
        assertEquals(listOf(0, 2), hold0.queueIndices)

        val hold800 = resolvePosterQueueAndOverlap(lines, positionMs = 2500L, holdMs = 800)
        assertTrue(0 in hold800.displayState.illuminatedIndices)
        assertEquals(0, hold800.focusIndex)

        val holdInfinite = resolvePosterQueueAndOverlap(lines, positionMs = 3400L, holdMs = -1)
        assertTrue(0 in holdInfinite.displayState.illuminatedIndices)

        // Once line 2 enters visual window at 3600ms, infinite hold releases line 0.
        val afterNextEntry = resolvePosterQueueAndOverlap(lines, positionMs = 3650L, holdMs = -1)
        assertTrue(0 !in afterNextEntry.displayState.illuminatedIndices)
    }

    @Test
    fun fitPosterTextShrinksAndEllipsizesWithinMaxWidth() {
        val paint = testPaint(50f)
        val longText = "This is a very long lyric line that definitely exceeds the narrow track slot width"
        val maxW = 240f
        val (fitted, scale) = fitPosterText(longText, paint, maxWidthPx = maxW, minFitScale = 0.78f)
        assertEquals(0.78f, scale, 0.001f)
        assertTrue(fitted.endsWith("…") || fitted.length < longText.length)
        assertTrue(paint.measureText(fitted) * scale <= maxW + 2f)
    }

    @Test
    fun colorFieldPass1InvertedInkDrawsRubyAndInlinePronunciationOnLightPaper() {
        // Seed = 3 selects colorFieldBackdrop case 3: right half (x >= 0.58 * w) is light paper (inkRegion).
        // Put a second word with Ruby + inline pronunciation so it sits squarely in the right half (x >= 352),
        // verifying that pass == 1 draws dark inverted ink for both Ruby and inline pronunciation.
        val line = LyricLine(
            timeMs = 1000L,
            text = "運命の 生命",
            endMs = 3000L,
            parts = listOf(
                TimedTextPart(from = 0, until = 4, text = "運命の ", startMs = 1000L, endMs = 1800L),
                TimedTextPart(
                    from = 4,
                    until = 6,
                    text = "生命",
                    sourceStartMs = 1800L,
                    sourceEndMs = 3000L,
                    startMs = 1800L,
                    endMs = 3000L,
                    ruby = listOf(
                        LyricRubyPart("い", 1800L, 2200L),
                        LyricRubyPart("の", 2200L, 2600L),
                        LyricRubyPart("ち", 2600L, 3000L)
                    )
                )
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "unmeino inochi",
                parts = listOf(
                    TimedTextPart(0, 7, "unmeino", startMs = 1000L, endMs = 1800L),
                    TimedTextPart(8, 14, "inochi", startMs = 1800L, endMs = 3000L)
                )
            )
        )

        val paint = testPaint(84f)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showRuby = true,
                showPronunciation = true,
                alignPronunciation = true
            ),
            grouping = PosterWordGrouping.COLLAGE
        )
        val rightBlock = wordLine.blocks.last()
        assertNotNull(rightBlock.rubyTrack)
        assertNotNull(rightBlock.inlinePronTrack)

        val w = 600
        val h = 400
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val androidCanvas = Canvas(bitmap)
        val drawScope = CanvasDrawScope()
        val shots = listOf(
            PreparedColorFieldShot(
                blocks = wordLine.blocks,
                boxes = posterTypeLayout(wordLine.blocks, w.toFloat(), h * 0.65f, seed = 3, sonnet = false),
                seed = 3,
                displayStartMs = 1000L,
                displayEndMs = 3000L
            )
        )
        drawScope.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = ComposeCanvas(androidCanvas),
            size = Size(w.toFloat(), h.toFloat())
        ) {
            drawColorFieldForeground(
                shots = shots,
                positionMs = 3000L,
                ambientSeconds = 0f,
                paint = paint,
                accent = Color(0xFF4285F4),
                surfaceMode = PosterSurfaceMode.FullScreen
            )
        }

        // In seed % 6 == 3, x >= 0.58 * w (x >= 348) is light paper (#B5B5B5).
        // Verify dark inverted ink (< 60 RGB) exists in both the upper annotation band and the body band inside x >= 352.
        val centerY = (h * 0.51f).toInt()
        var foundDarkAnnotationInk = false
        var foundDarkBodyInk = false
        for (y in (centerY - 120).coerceAtLeast(0)..(centerY - 20)) {
            for (x in 352 until w - 20) {
                val p = bitmap.getPixel(x, y)
                if (AndroidColor.red(p) < 60 && AndroidColor.green(p) < 60 && AndroidColor.blue(p) < 60) {
                    foundDarkAnnotationInk = true
                }
            }
        }
        for (y in (centerY - 15)..(centerY + 60).coerceAtMost(h - 1)) {
            for (x in 352 until w - 20) {
                val p = bitmap.getPixel(x, y)
                if (AndroidColor.red(p) < 60 && AndroidColor.green(p) < 60 && AndroidColor.blue(p) < 60) {
                    foundDarkBodyInk = true
                }
            }
        }
        assertTrue("Expected pass == 1 dark inverted ink for body on light paper", foundDarkBodyInk)
        assertTrue("Expected pass == 1 dark inverted ink for Ruby/pronunciation on light paper", foundDarkAnnotationInk)
    }

    @Test
    fun sonnetCollageStaysWithinReferenceGuidesAndGlowPaginatesLongLines() {
        val paint = testPaint(110f)
        val longLine = LyricLine(
            timeMs = 1000L,
            text = "One two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen nineteen twenty twentyone twentytwo twentythree twentyfour",
            endMs = 9000L
        )
        val wordLine = buildPosterWordLine(
            line = longLine,
            paint = paint,
            config = VocalRenderConfig(showRuby = true, showPronunciation = false),
            grouping = PosterWordGrouping.COLLAGE
        )
        val w = 840f
        val h = 420f

        // Glow paginates an overflowing 24-word line into >= 2 pages before shrinking below 0.58.
        val glowPages = posterCollagePages(wordLine.blocks, w, h * 0.65f, seed = 7, sonnet = false)
        assertTrue("Long line should split into multiple collage pages (got ${glowPages.size})", glowPages.size >= 2)
        assertEquals(wordLine.blocks.size, glowPages.sumOf { it.blocks.size })

        // Sonnet boxes (including top annotation height) stay strictly between h * 0.335f and h * 0.685f.
        val sonnetPages = posterCollagePages(wordLine.blocks, w * 0.81f, h * 0.36f, seed = 7, sonnet = true)
        assertTrue(sonnetPages.isNotEmpty())
        val topGuide = h * 0.335f
        val bottomGuide = h * 0.685f
        sonnetPages.forEach { page ->
            page.boxes.forEach { box ->
                val angle = box.rotation * PI.toFloat() / 180f
                val halfH = (abs(sin(angle)) * box.width + abs(cos(angle)) * box.height) / 2f
                val boxTop = h * 0.51f + box.y - halfH
                val boxBottom = h * 0.51f + box.y + halfH
                assertTrue("Sonnet box top ($boxTop) must stay below upper guide ($topGuide)", boxTop >= topGuide - 1f)
                assertTrue("Sonnet box bottom ($boxBottom) must stay above lower guide ($bottomGuide)", boxBottom <= bottomGuide + 1f)
            }
        }
    }

    @Test
    fun allFiveCanvasThemesAndFlowComposeWithoutErrorsAndRespectMoreTtml() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
            <transliterations><transliteration xml:lang="zh-Latn">
            <text for="L1"><span begin="1s" end="4s">jia</span><span begin="5s" end="9s">yi</span></text>
            </transliteration></transliterations>
            <translations><translation xml:lang="en">
            <text for="L1">Gap preserved</text>
            </translation></translations>
            </iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="9s" itunes:key="L1"><span begin="1s" end="4s">甲</span>中<span begin="5s" end="9s">乙</span></p>
            <p begin="6s" end="11s" itunes:key="L2">下一行</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        val pos = mutableLongStateOf(4500L)
        val time = mutableStateOf(4.5f)
        val styleState = mutableStateOf(PosterLyricStyle.Orbit)

        compose.setContent {
            Box(Modifier.size(840.dp, 480.dp)) {
                PosterLyricScene(
                    style = styleState.value,
                    lyrics = prepared.lines,
                    currentIndex = 0,
                    position = pos,
                    time = time,
                    fallbackTitle = "Title",
                    showTranslation = true,
                    showPronunciation = true,
                    fontWeight = FontWeight.ExtraBold,
                    fontScale = 1.4f,
                    showRuby = true,
                    pronunciationAligned = true,
                    pronunciationBelow = false,
                    fauxWordTimingEnabled = true,
                    lineEndHoldMs = 800
                )
            }
        }

        for (style in PosterLyricStyle.entries) {
            styleState.value = style
            compose.waitForIdle()
            compose.onAllNodesWithTag("lyric-scene-${style.name}").onFirst().assertIsDisplayed()
            if (style == PosterLyricStyle.Flow) {
                // Flow mounts AppleMusicLyricLine with full More.ttml text ("甲中乙") and translation.
                compose.onNodeWithText("Gap preserved").assertIsDisplayed()
            } else {
                compose.onNodeWithTag("theater-current-lyric").assertIsDisplayed()
            }
        }
    }

    @Test
    fun desktopPosterOverlayRendersAllThreeStylesWithSwitchesAndMoreTtml() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
            <transliterations><transliteration xml:lang="zh-Latn">
            <text for="L1"><span begin="1s" end="4s">jia</span><span begin="5s" end="10s">yi</span></text>
            </transliteration></transliterations>
            </iTunesMetadata></metadata></head>
            <body><div>
            <p begin="1s" end="10s" itunes:key="L1"><span begin="1s" end="4s">甲</span>中<span begin="5s" end="10s">乙</span></p>
            <p begin="10.5s" end="14s" itunes:key="L2">后一行</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)
        val published = PublishedPlaybackLyrics(instance = 1L, songKey = "k", prepared = prepared)
        val pair = published.desktopPair(0, showTranslation = true, showPronunciation = true)
        assertNotNull(pair)
        val line = pair!!.first
        val nextLine = prepared.lines.getOrNull(1)
        assertNotNull(nextLine)

        // Verify PosterWordLine built for overlay preserves static "中" and respects switches.
        val paint = testPaint(48f)
        val aligned = buildPosterWordLine(
            line = line,
            nextLine = nextLine,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = false,
                showRuby = true,
                showPronunciation = true,
                alignPronunciation = true
            ),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertEquals(listOf("甲", "中", "乙"), aligned.blocks.map { it.text })
        assertNull(aligned.separatePronunciation)

        val separate = buildPosterWordLine(
            line = line,
            nextLine = nextLine,
            paint = paint,
            config = VocalRenderConfig(
                fauxWordTimingEnabled = true,
                showRuby = false,
                showPronunciation = true,
                alignPronunciation = false
            ),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertNotNull(separate.separatePronunciation)

        val pos = mutableLongStateOf(4500L)
        val overlayStyle = mutableStateOf(PosterOverlayStyle.ColorField)
        compose.setContent {
            Box(Modifier.size(320.dp, 140.dp)) {
                PosterLyricOverlayLine(
                    style = overlayStyle.value,
                    line = line,
                    nextLine = nextLine,
                    position = pos,
                    fontFamily = null,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1f,
                    textSizeSp = 24f,
                    contentAlpha = 1f,
                    accent = Color(0xFF4285F4),
                    showBackdrop = true,
                    showPronunciation = true,
                    showRuby = true,
                    pronunciationAligned = true,
                    fauxWordTimingEnabled = true,
                    playing = false,
                    horizontalPadding = 6.dp
                )
            }
        }

        for (style in PosterOverlayStyle.entries) {
            overlayStyle.value = style
            compose.waitForIdle()
        }
    }

    @Test
    fun collageAndColorFieldPagesAreAllReachableWithoutWordTimingAndPreserveOrder() {
        val paint = testPaint(120f)
        val fiftyChars = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥天地玄黄宇宙洪荒日月盈昃辰宿列张寒来"
        assertEquals(50, fiftyChars.length)

        val untimedLine = LyricLine(timeMs = 1000L, text = fiftyChars, endMs = 9000L)
        val untimedWordLine = buildPosterWordLine(
            line = untimedLine,
            paint = paint,
            config = VocalRenderConfig(fauxWordTimingEnabled = false),
            grouping = PosterWordGrouping.COLLAGE
        )
        assertTrue(
            "Untimed line must not have fake firstStartMs written",
            untimedWordLine.blocks.all { it.firstStartMs == null }
        )

        val sonnetPages = posterCollagePages(
            blocks = untimedWordLine.blocks,
            width = 680f,
            height = 170f,
            seed = fiftyChars.hashCode(),
            sonnet = true,
            lineStartMs = 1000L,
            lineEndMs = 9000L
        )
        val glowPages = posterCollagePages(
            blocks = untimedWordLine.blocks,
            width = 680f,
            height = 240f,
            seed = fiftyChars.hashCode(),
            sonnet = false,
            lineStartMs = 1000L,
            lineEndMs = 9000L
        )
        val cfShots = prepareColorFieldShots(
            blocks = untimedWordLine.blocks,
            width = 840f,
            height = 310f,
            seed = fiftyChars.hashCode(),
            lineStartMs = 1000L,
            lineEndMs = 9000L
        )

        assertTrue("Sonnet should generate multiple pages (${sonnetPages.size})", sonnetPages.size >= 2)
        assertTrue("Glow should generate multiple pages (${glowPages.size})", glowPages.size >= 2)
        assertTrue("ColorField should generate multiple shots (${cfShots.size})", cfShots.size >= 2)

        // Every page/shot is reached during 1000..8999 and preserves full text in display order.
        val sampleTimes = (1000L..8999L step 25L).toList() + listOf(8999L)
        val reachedSonnet = sampleTimes.map { selectCollagePage(sonnetPages, it) }.distinct()
        val reachedGlow = sampleTimes.map { selectCollagePage(glowPages, it) }.distinct()
        val reachedCf = sampleTimes.mapNotNull { selectColorFieldShot(cfShots, it) }.distinct()
        assertEquals(sonnetPages.size, reachedSonnet.size)
        assertEquals(glowPages.size, reachedGlow.size)
        assertEquals(cfShots.size, reachedCf.size)
        assertEquals(fiftyChars, reachedSonnet.flatMap { it.blocks }.joinToString("") { it.text })
        assertEquals(fiftyChars, reachedGlow.flatMap { it.blocks }.joinToString("") { it.text })
        assertEquals(fiftyChars, reachedCf.flatMap { it.blocks }.joinToString("") { it.text })

        // Forward and backward seeks must select identical pages/shots.
        val forward = (1000L..8999L step 200L).map { selectColorFieldShot(cfShots, it) }
        val backward = (1000L..8999L step 200L).reversed().map { selectColorFieldShot(cfShots, it) }.reversed()
        assertEquals(forward, backward)

        // Mixed-timing lines: timed -> static middle -> timed; timed -> static tail with gap; timed -> static tail with 0ms gap.
        val mixedMiddle = LyricLine(
            timeMs = 1000L,
            text = "甲乙丙丁戊己庚辛",
            endMs = 6000L,
            parts = listOf(
                TimedTextPart(0, 1, "甲", startMs = 1000L, endMs = 1800L),
                TimedTextPart(1, 7, "乙丙丁戊己庚", startMs = null, endMs = null),
                TimedTextPart(7, 8, "辛", startMs = 5000L, endMs = 6000L)
            )
        )
        val mixedMiddleLine = buildPosterWordLine(mixedMiddle, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        val mixedMiddleShots = prepareColorFieldShots(mixedMiddleLine.blocks, 840f, 310f, seed = 11, lineStartMs = 1000L, lineEndMs = 6000L)
        assertTrue(mixedMiddleShots.isNotEmpty())
        assertEquals("甲乙丙丁戊己庚辛", mixedMiddleShots.flatMap { it.blocks }.joinToString("") { it.text })

        val staticTailGap = LyricLine(
            timeMs = 1000L,
            text = "甲乙丙丁戊己庚辛",
            endMs = 6000L,
            parts = listOf(
                TimedTextPart(0, 2, "甲乙", startMs = 1000L, endMs = 2200L),
                TimedTextPart(2, 8, "丙丁戊己庚辛", startMs = null, endMs = null)
            )
        )
        val staticTailGapLine = buildPosterWordLine(staticTailGap, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        val staticTailGapShots = prepareColorFieldShots(staticTailGapLine.blocks, 840f, 310f, seed = 12, lineStartMs = 1000L, lineEndMs = 6000L)
        assertTrue(staticTailGapShots.size >= 2)
        assertEquals("甲乙丙丁戊己庚辛", staticTailGapShots.flatMap { it.blocks }.joinToString("") { it.text })

        val staticTailZeroGap = LyricLine(
            timeMs = 1000L,
            text = "甲乙丙丁戊己庚辛",
            endMs = 5000L,
            parts = listOf(
                TimedTextPart(0, 2, "甲乙", startMs = 1000L, endMs = 5000L),
                TimedTextPart(2, 8, "丙丁戊己庚辛", startMs = null, endMs = null)
            )
        )
        val zeroGapLine = buildPosterWordLine(staticTailZeroGap, paint = paint, grouping = PosterWordGrouping.COLLAGE)
        val zeroGapShots = prepareColorFieldShots(zeroGapLine.blocks, 840f, 310f, seed = 13, lineStartMs = 1000L, lineEndMs = 5000L)
        assertTrue(zeroGapShots.isNotEmpty())
        assertEquals("甲乙丙丁戊己庚辛", zeroGapShots.flatMap { it.blocks }.joinToString("") { it.text })

        // Very short untimed line (500ms) merges to 1 page.
        val shortPages = posterCollagePages(
            blocks = untimedWordLine.blocks,
            width = 680f,
            height = 170f,
            seed = fiftyChars.hashCode(),
            sonnet = true,
            lineStartMs = 1000L,
            lineEndMs = 1500L
        )
        assertEquals(1, shortPages.size)
        assertEquals(fiftyChars, shortPages[0].blocks.joinToString("") { it.text })
    }

    @Test
    fun focusIlluminationDimsCanvasPixelsAcrossHoldSettingsAndLongInterlude() {
        val lines = listOf(
            LyricLine(1000L, "First line", endMs = 2000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(4000L, "Second line", endMs = 5500L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY),
            LyricLine(15000L, "After interlude", endMs = 17000L, id = "p3", groupId = "g3", role = VocalRole.PRIMARY)
        )

        // At end + 500ms (2500ms): holdMs = 0 -> false, holdMs = 800 -> true, holdMs = -1 -> true.
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 2500L, holdMs = 0).isFocusIlluminated)
        assertTrue(resolvePosterQueueAndOverlap(lines, positionMs = 2500L, holdMs = 800).isFocusIlluminated)
        assertTrue(resolvePosterQueueAndOverlap(lines, positionMs = 2500L, holdMs = -1).isFocusIlluminated)

        // At end + 900ms (2900ms): holdMs = 0 -> false, holdMs = 800 -> false, holdMs = -1 -> true.
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 2900L, holdMs = 0).isFocusIlluminated)
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 2900L, holdMs = 800).isFocusIlluminated)
        assertTrue(resolvePosterQueueAndOverlap(lines, positionMs = 2900L, holdMs = -1).isFocusIlluminated)

        // Next-group advance handoff: at 3650ms (line 1 enters visual window at 3600ms), infinite hold releases line 0;
        // once line 1 starts at 4000ms, focus hands off to line 1 illuminated.
        val releaseAtNextEntry = resolvePosterQueueAndOverlap(lines, positionMs = 3650L, holdMs = -1)
        assertFalse(releaseAtNextEntry.isFocusIlluminated)
        val handoff = resolvePosterQueueAndOverlap(lines, positionMs = 4050L, holdMs = -1)
        assertEquals(1, handoff.focusIndex)
        assertTrue(handoff.isFocusIlluminated)

        // Long interlude after line 1 (5500ms..15000ms, gap = 9500ms >= 7000ms): all three hold policies dim.
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 8000L, holdMs = 0).isFocusIlluminated)
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 8000L, holdMs = 800).isFocusIlluminated)
        assertFalse(resolvePosterQueueAndOverlap(lines, positionMs = 8000L, holdMs = -1).isFocusIlluminated)

        // Pixel verification: render ColorField, Glow, Sonnet, and WordBlock + SeparatePronunciation at illumination = 1f vs 0f.
        val line = LyricLine(
            timeMs = 1000L,
            text = "Glowing Horizon",
            endMs = 2000L,
            parts = listOf(
                TimedTextPart(0, 7, "Glowing", startMs = 1000L, endMs = 1500L),
                TimedTextPart(8, 15, "Horizon", startMs = 1500L, endMs = 2000L)
            ),
            pronunciationTrack = SelectedCompanionTrack(text = "glo-wing ho-ri-zon")
        )
        val paint = testPaint(64f)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(showRuby = false, showPronunciation = true, alignPronunciation = false),
            grouping = PosterWordGrouping.COLLAGE
        )
        val w = 480
        val h = 240
        val postEndPos = 2900L

        fun avgBrightness(drawBlock: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): Double {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(AndroidColor.BLACK)
            CanvasDrawScope().draw(
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = ComposeCanvas(c),
                size = Size(w.toFloat(), h.toFloat())
            ) {
                drawBlock()
            }
            var sum = 0.0
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val p = bmp.getPixel(x, y)
                    sum += (AndroidColor.red(p) + AndroidColor.green(p) + AndroidColor.blue(p)) / 3.0
                }
            }
            return sum / (w * h)
        }

        val cfShots = prepareColorFieldShots(wordLine.blocks, w.toFloat(), h * 0.65f, seed = 2, lineStartMs = 1000L, lineEndMs = 2000L)
        val cfMode = PosterSurfaceMode.DesktopOverlay(showBackdrop = false, outlineColor = null)
        val cfLit = avgBrightness {
            drawColorFieldForeground(cfShots, postEndPos, 2.9f, paint, Color.Cyan, cfMode, illumination = 1f)
        }
        val cfDim = avgBrightness {
            drawColorFieldForeground(cfShots, postEndPos, 2.9f, paint, Color.Cyan, cfMode, illumination = 0f)
        }
        assertTrue("ColorField lit ($cfLit) must exceed dimmed ($cfDim) and remain non-zero", cfLit > cfDim * 1.8 && cfDim > 0.2)

        val glowPages = posterCollagePages(wordLine.blocks, w.toFloat(), h * 0.65f, seed = 2, sonnet = false, lineStartMs = 1000L, lineEndMs = 2000L)
        val glowLit = avgBrightness {
            drawGlowForeground(listOf(wordLine), wordLine, glowPages, postEndPos, 2.9f, paint, PosterSurfaceMode.FullScreen, illumination = 1f)
        }
        val glowDim = avgBrightness {
            drawGlowForeground(listOf(wordLine), wordLine, glowPages, postEndPos, 2.9f, paint, PosterSurfaceMode.FullScreen, illumination = 0f)
        }
        assertTrue("Glow lit ($glowLit) must exceed dimmed ($glowDim) and remain non-zero", glowLit > glowDim * 1.5 && glowDim > 0.2)

        val sonnetPages = posterCollagePages(wordLine.blocks, w * 0.81f, h * 0.36f, seed = 2, sonnet = true, lineStartMs = 1000L, lineEndMs = 2000L)
        val sonnetMode = PosterSurfaceMode.DesktopOverlay(showBackdrop = false, outlineColor = null)
        val sonnetLit = avgBrightness {
            drawSonnetForeground(wordLine, sonnetPages, postEndPos, 2.9f, 2, emptyList(), paint, null, sonnetMode, illumination = 1f)
        }
        val sonnetDim = avgBrightness {
            drawSonnetForeground(wordLine, sonnetPages, postEndPos, 2.9f, 2, emptyList(), paint, null, sonnetMode, illumination = 0f)
        }
        assertTrue("Sonnet lit ($sonnetLit) must exceed dimmed ($sonnetDim) and remain non-zero", sonnetLit > sonnetDim * 1.8 && sonnetDim > 0.2)

        val blockLit = avgBrightness {
            val nc = drawContext.canvas.nativeCanvas
            val op = posterEffectiveOpacity(1f, 1f)
            drawPosterWordBlock(nc, paint, wordLine.blocks.first(), 60f, 120f, postEndPos, Color.White, unlit = 0.45f, opacity = op)
            wordLine.separatePronunciation?.let { sep ->
                drawPosterSeparatePronunciation(nc, paint, sep, wordLine.prepared, 240f, 180f, 400f, postEndPos, Color.White, opacity = op)
            }
        }
        val blockDim = avgBrightness {
            val nc = drawContext.canvas.nativeCanvas
            val op = posterEffectiveOpacity(1f, 0f)
            drawPosterWordBlock(nc, paint, wordLine.blocks.first(), 60f, 120f, postEndPos, Color.White, unlit = 0.45f, opacity = op)
            wordLine.separatePronunciation?.let { sep ->
                drawPosterSeparatePronunciation(nc, paint, sep, wordLine.prepared, 240f, 180f, 400f, postEndPos, Color.White, opacity = op)
            }
        }
        assertTrue("WordBlock+SepPron lit ($blockLit) must exceed dimmed ($blockDim) and remain non-zero", blockLit > blockDim * 1.8 && blockDim > 0.2)
    }

    @Test
    fun sharedTrackWindowHandlesLeadingOverlappingTrailingAndStandaloneBackgrounds() {
        val lines = listOf(
            // Group 1: leading attached background (idx 0) before primary (idx 1), plus trailing attached background (idx 2)
            LyricLine(1000L, "(Lead bg)", endMs = 1500L, id = "b0", groupId = "g1", role = VocalRole.BACKGROUND),
            LyricLine(1500L, "Main one", endMs = 3000L, id = "p1", groupId = "g1", role = VocalRole.PRIMARY),
            LyricLine(3000L, "(Trail bg)", endMs = 4500L, id = "b2", groupId = "g1", role = VocalRole.BACKGROUND),
            // Standalone background (no groupId / no primary)
            LyricLine(5500L, "(Solo bg)", endMs = 7000L, id = "b3", groupId = "", role = VocalRole.BACKGROUND),
            // Group 2: primary + overlapping background
            LyricLine(8000L, "Main two", endMs = 10000L, id = "p2", groupId = "g2", role = VocalRole.PRIMARY),
            LyricLine(8200L, "(Overlap bg)", endMs = 9500L, id = "b4", groupId = "g2", role = VocalRole.BACKGROUND)
        )

        val interludes = lines.interludes()
        val policy = resolveLineHoldPolicy(holdMs = 800, interludes = interludes)
        val timeline = LyricTimelines.get(lines, holdPolicy = policy)
        val displayIndex = LyricDisplayIndex.from(lines, interludes = interludes)
        val trackQueue = PosterTrackQueue.from(lines, displayIndex)

        // Primary-only main track queue: all backgrounds stay out of queueIndices and route to secondaryTopIndex.
        assertEquals(listOf(1, 4), trackQueue.queueIndices)
        assertEquals(-1, trackQueue.slotFor(0))
        assertEquals(0, trackQueue.slotFor(1))
        assertEquals(-1, trackQueue.slotFor(2))
        assertEquals(-1, trackQueue.slotFor(3))
        assertEquals(1, trackQueue.slotFor(4))
        assertEquals(-1, trackQueue.slotFor(5))

        // Check forward & reverse positions:
        // 1200ms: leading bg (0) goes to secondaryTopIndex while no primary has started;
        // 2000ms: primary (1) is focus; 3500ms: primary (1) remains focus while trailing bg (2) goes to secondaryTopIndex;
        // 6000ms: primary (1) remains focus while standalone bg (3) goes to secondaryTopIndex;
        // 8500ms: overlapping primary (4) + bg (5) -> primary 4 is focus and bg 5 goes to secondaryTopIndex.
        val positions = listOf(1200L, 2000L, 3500L, 6000L, 8500L, 6000L, 3500L, 2000L, 1200L)
        for (pos in positions) {
            val state = resolvePosterQueueAndOverlap(lines, trackQueue, displayIndex, timeline, pos)
            val window = buildPosterTrackWindow(
                trackQueue = trackQueue,
                focusSlotIndex = state.focusQueuePosition,
                focusLineIndex = state.focusIndex,
                backCount = 2,
                aheadCount = 2
            )
            if (pos == 1200L) {
                assertEquals(-1, state.focusIndex)
                assertEquals(0, state.secondaryTopIndex)
                assertTrue(window.isEmpty())
            } else {
                assertEquals("Exactly one focus at $pos", 1, window.count { it.isFocus })
                assertEquals("Focus displayLineIndex matches state.focusIndex at $pos", state.focusIndex, window.single { it.isFocus }.displayLineIndex)
            }
            if (pos == 3500L) {
                assertEquals("Main focus stays on primary 1 during trailing bg", 1, state.focusIndex)
                assertEquals(0, window.single { it.isFocus }.slotIndex)
                assertEquals(2, state.secondaryTopIndex)
            }
            if (pos == 6000L) {
                assertEquals("Main focus stays on primary 1 during standalone bg", 1, state.focusIndex)
                assertEquals(3, state.secondaryTopIndex)
            }
            if (pos == 8500L) {
                assertEquals("Overlapping primary wins focus over attached bg", 4, state.focusIndex)
                assertEquals(5, state.secondaryTopIndex)
            }
        }
    }

    @Test
    fun orbitLayoutCentersFocusSlotAndOrdersTiltedEllipseByDepthInLandscapeAndPortrait() {
        val sampleTexts = listOf(
            "あの夏の日に見上げた夜空の花火",
            "消えない記憶の欠片が胸に響く",
            "静かに揺れる波音に耳を澄ませて",
            "遠い約束を今も覚えているから",
            "光と影が織りなす季節の途中で"
        )
        val lines = sampleTexts.mapIndexed { i, text ->
            LyricLine(
                timeMs = 1000L + i * 3000L,
                text = text,
                endMs = 4000L + i * 3000L,
                pronunciationTrack = SelectedCompanionTrack(text = "romanization line $i")
            )
        }

        val viewports = listOf(
            2400f to 1080f,
            840f to 480f,
            1080f to 2400f
        )

        for ((w, h) in viewports) {
            val fontPx = minOf(w * 0.065f, h * 0.155f) * 1.4f
            val paint = testPaint(fontPx)
            val focusIdx = 2
            val activeWordLine = buildPosterWordLine(
                line = lines[focusIdx],
                nextLine = lines.getOrNull(focusIdx + 1),
                paint = paint,
                config = VocalRenderConfig(showPronunciation = true, alignPronunciation = false),
                grouping = PosterWordGrouping.FLOW
            )
            val slots = lines.mapIndexed { idx, line ->
                val wl = if (idx == focusIdx) activeWordLine else buildPosterWordLine(
                    line = line,
                    nextLine = lines.getOrNull(idx + 1),
                    paint = paint,
                    grouping = PosterWordGrouping.FLOW
                )
                PosterTrackSlot(idx, idx, isFocus = idx == focusIdx) to wl
            }

            val edgeMargin = w * 0.04f
            val focusLine = lines[focusIdx]
            for (pos in listOf(focusLine.timeMs, (focusLine.timeMs + focusLine.endMs) / 2, focusLine.endMs)) {
                val progress = ((pos - focusLine.timeMs).toFloat() / (focusLine.endMs - focusLine.timeMs)).coerceIn(0f, 1f)
                val placed = computeOrbitLayout(
                    slots = slots,
                    animatedFocusPos = focusIdx.toFloat(),
                    canvasWidth = w,
                    canvasHeight = h,
                    fontPx = fontPx,
                    lineProgress = progress
                )
                val focusSlot = placed.single { it.slot.isFocus }
                assertEquals("Focus slot must be horizontally centered at ${w}x${h}", w * 0.5f, focusSlot.x, 0.5f)
                assertTrue("Focus slot must stay within horizontal margins at ${w}x${h}", focusSlot.rect.left >= edgeMargin - 0.5f && focusSlot.rect.right <= w - edgeMargin + 0.5f)
                // Depth sorting: back-to-front monotonic depth order
                for (i in 1 until placed.size) {
                    assertTrue("Placed slots must be sorted by depth", placed[i].depth >= placed[i - 1].depth - 1e-5f)
                }
            }
        }
    }

    @Test
    fun desktopColorFieldBackdropAndInvertedInkShareActiveShotSeedOnLaterShots() {
        val line = LyricLine(
            timeMs = 1000L,
            text = "Alpha Beta Gamma Delta Epsilon Zeta Eta Theta",
            endMs = 9000L
        )
        val paint = testPaint(56f)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            grouping = PosterWordGrouping.COLLAGE
        )
        val w = 600
        val h = 400
        // Pick a deterministic seed where shot 1 uses case 3 (x >= 0.58 * w light paper) while seed % 6 != 3.
        val seed = (0..100).first { candidate ->
            val shots = prepareColorFieldShots(wordLine.blocks, w.toFloat(), h * 0.65f, candidate, 1000L, 9000L)
            shots.size >= 2 &&
                Math.floorMod(shots[1].seed, 6) == 3 &&
                Math.floorMod(candidate, 6) != 3
        }
        val shots = prepareColorFieldShots(wordLine.blocks, w.toFloat(), h * 0.65f, seed, 1000L, 9000L)
        val shot1 = shots[1]
        val shot1Mid = (shot1.displayStartMs + shot1.displayEndMs) / 2L

        fun renderShot1(invertOnPaper: Boolean): Bitmap {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            // Medium dark gray background so overlay paper (0xB5B5B5 @ 12%) is visibly lighter than inverted ink (0x090909).
            canvas.drawColor(AndroidColor.rgb(48, 48, 48))
            CanvasDrawScope().draw(
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = ComposeCanvas(canvas),
                size = Size(w.toFloat(), h.toFloat())
            ) {
                drawColorFieldForeground(
                    shots = shots,
                    positionMs = shot1Mid,
                    ambientSeconds = shot1Mid / 1000f,
                    paint = paint,
                    accent = Color(0xFF4285F4),
                    surfaceMode = PosterSurfaceMode.DesktopOverlay(
                        showBackdrop = invertOnPaper,
                        outlineColor = null
                    )
                )
            }
            return bmp
        }

        val withInvert = renderShot1(invertOnPaper = true)
        val withoutInvert = renderShot1(invertOnPaper = false)

        // In shot1.seed % 6 == 3, light paper is x >= 0.58 * w (348).
        var darkInkOnPaper = 0
        var darkInkOutsidePaper = 0
        var darkInkWhenDisabled = 0
        for (y in 40 until h - 40) {
            for (x in 20 until w - 20) {
                val pOn = withInvert.getPixel(x, y)
                val isDarkInkOn = AndroidColor.red(pOn) < 25 && AndroidColor.green(pOn) < 25 && AndroidColor.blue(pOn) < 25
                if (isDarkInkOn) {
                    if (x >= 352) darkInkOnPaper++ else if (x < 330) darkInkOutsidePaper++
                }
                val pOff = withoutInvert.getPixel(x, y)
                if (AndroidColor.red(pOff) < 25 && AndroidColor.green(pOff) < 25 && AndroidColor.blue(pOff) < 25) {
                    darkInkWhenDisabled++
                }
            }
        }
        assertTrue("Expected dark inverted ink pixels inside shot 1 light paper region (got $darkInkOnPaper)", darkInkOnPaper > 20)
        assertEquals("Expected zero dark inverted ink pixels outside shot 1 paper region", 0, darkInkOutsidePaper)
        assertEquals("Expected zero dark inverted ink pixels when invertOnPaper = false", 0, darkInkWhenDisabled)
    }

    @Test
    fun steadyPlaybackFramesPerformZeroRebuildsLayoutsOrTextFitting() {
        val lines = listOf(
            LyricLine(
                timeMs = 1000L,
                text = "First line steady playback",
                endMs = 4000L,
                translationTrack = SelectedCompanionTrack(text = "Translation one"),
                pronunciationTrack = SelectedCompanionTrack(text = "pronunciation one")
            ),
            LyricLine(
                timeMs = 4500L,
                text = "Second line",
                endMs = 7000L
            )
        )
        val pos = mutableLongStateOf(1500L)
        val time = mutableStateOf(1.5f)
        val styleState = mutableStateOf(PosterLyricStyle.Orbit)

        val showOverlayState = mutableStateOf(false)
        val overlayStyleState = mutableStateOf(PosterOverlayStyle.ColorField)

        compose.setContent {
            if (!showOverlayState.value) {
                Box(Modifier.size(840.dp, 480.dp)) {
                    PosterLyricScene(
                        style = styleState.value,
                        lyrics = lines,
                        currentIndex = 0,
                        position = pos,
                        time = time,
                        fallbackTitle = "Title",
                        showTranslation = true,
                        showPronunciation = true,
                        fontWeight = FontWeight.ExtraBold,
                        fontScale = 1.2f,
                        showRuby = true,
                        pronunciationAligned = false,
                        pronunciationBelow = false,
                        fauxWordTimingEnabled = true,
                        lineEndHoldMs = 800
                    )
                }
            } else {
                Box(Modifier.size(320.dp, 140.dp)) {
                    PosterLyricOverlayLine(
                        style = overlayStyleState.value,
                        line = lines[0],
                        nextLine = lines[1],
                        position = pos,
                        fontFamily = null,
                        fontWeight = FontWeight.Bold,
                        fontScale = 1f,
                        textSizeSp = 24f,
                        contentAlpha = 1f,
                        accent = Color(0xFF4285F4),
                        showBackdrop = true,
                        showPronunciation = true,
                        time = time,
                        horizontalPadding = 6.dp
                    )
                }
            }
        }

        val testedStyles = listOf(
            PosterLyricStyle.Orbit,
            PosterLyricStyle.Clock,
            PosterLyricStyle.ColorField,
            PosterLyricStyle.Glow,
            PosterLyricStyle.Sonnet
        )
        for (style in testedStyles) {
            styleState.value = style
            pos.longValue = 1500L
            time.value = 1.5f
            compose.waitForIdle()
            PosterCoreCounters.reset()

            for (framePos in 1600L..2500L step 100L) {
                pos.longValue = framePos
                time.value = framePos / 1000f
                compose.waitForIdle()
            }

            assertEquals("$style wordLineBuildCalls", 0, PosterCoreCounters.wordLineBuildCalls)
            assertEquals("$style layoutCalls", 0, PosterCoreCounters.layoutCalls)
            assertEquals("$style colorFieldShotBuildCalls", 0, PosterCoreCounters.colorFieldShotBuildCalls)
            assertEquals("$style fitTextCalls", 0, PosterCoreCounters.fitTextCalls)
            assertEquals("$style backdropMeasureCalls", 0, PosterCoreCounters.backdropMeasureCalls)
        }

        // Also verify desktop PosterLyricOverlayLine performs zero per-frame rebuilds/measurements across steady playback.
        showOverlayState.value = true
        for (overlayStyle in PosterOverlayStyle.entries) {
            overlayStyleState.value = overlayStyle
            pos.longValue = 1500L
            time.value = 1.5f
            compose.waitForIdle()
            PosterCoreCounters.reset()

            for (framePos in 1600L..2500L step 100L) {
                pos.longValue = framePos
                time.value = framePos / 1000f
                compose.waitForIdle()
            }

            assertEquals("Overlay $overlayStyle wordLineBuildCalls", 0, PosterCoreCounters.wordLineBuildCalls)
            assertEquals("Overlay $overlayStyle layoutCalls", 0, PosterCoreCounters.layoutCalls)
            assertEquals("Overlay $overlayStyle colorFieldShotBuildCalls", 0, PosterCoreCounters.colorFieldShotBuildCalls)
            assertEquals("Overlay $overlayStyle fitTextCalls", 0, PosterCoreCounters.fitTextCalls)
            assertEquals("Overlay $overlayStyle backdropMeasureCalls", 0, PosterCoreCounters.backdropMeasureCalls)
        }
    }

    @Test
    fun equalTimestampTtmlMakesAllColorFieldGlowAndSonnetShotsReachableAndIdenticalOnReverseSeek() {
        val fiftyChars = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥天地玄黄宇宙洪荒日月盈昃辰宿列张寒来"
        assertEquals(50, fiftyChars.length)
        val spans = fiftyChars.map { ch -> """<span begin="1s" end="9s">$ch</span>""" }.joinToString("")
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word" xml:lang="zh">
            <body><div>
            <p begin="1s" end="9s" itunes:key="L1">$spans</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        val line = preparePlaybackLyrics(loaded).lines.single()
        val paint = testPaint(120f)
        val wordLine = buildPosterWordLine(
            line = line,
            paint = paint,
            config = VocalRenderConfig(fauxWordTimingEnabled = false),
            grouping = PosterWordGrouping.COLLAGE
        )

        // Authored word sweep timestamps remain completely untouched.
        assertEquals(50, wordLine.blocks.size)
        wordLine.blocks.forEach { block ->
            assertEquals(listOf(SegmentTiming.Timed(1000L, 9000L)), block.bodyRuns.map { it.timing })
        }

        val cfShots = prepareColorFieldShots(wordLine.blocks, 840f, 310f, seed = 42, lineStartMs = 1000L, lineEndMs = 9000L)
        val glowPages = posterCollagePages(wordLine.blocks, 680f, 240f, seed = 42, sonnet = false, lineStartMs = 1000L, lineEndMs = 9000L)
        val sonnetPages = posterCollagePages(wordLine.blocks, 680f, 170f, seed = 42, sonnet = true, lineStartMs = 1000L, lineEndMs = 9000L)

        assertTrue("ColorField must produce >= 2 shots (${cfShots.size})", cfShots.size >= 2)
        assertTrue("Glow must produce >= 2 pages (${glowPages.size})", glowPages.size >= 2)
        assertTrue("Sonnet must produce >= 2 pages (${sonnetPages.size})", sonnetPages.size >= 2)

        for (i in 1 until cfShots.size) {
            assertTrue("ColorField shot $i start must strictly advance", cfShots[i].displayStartMs > cfShots[i - 1].displayStartMs)
        }
        for (i in 1 until glowPages.size) {
            assertTrue("Glow page $i start must strictly advance", glowPages[i].displayStartMs > glowPages[i - 1].displayStartMs)
        }
        for (i in 1 until sonnetPages.size) {
            assertTrue("Sonnet page $i start must strictly advance", sonnetPages[i].displayStartMs > sonnetPages[i - 1].displayStartMs)
        }

        val sampleTimes = (1000L..8999L step 25L).toList() + listOf(8999L)
        val reachedCf = sampleTimes.mapNotNull { selectColorFieldShot(cfShots, it) }.distinct()
        val reachedGlow = sampleTimes.map { selectCollagePage(glowPages, it) }.distinct()
        val reachedSonnet = sampleTimes.map { selectCollagePage(sonnetPages, it) }.distinct()
        assertEquals(cfShots.size, reachedCf.size)
        assertEquals(glowPages.size, reachedGlow.size)
        assertEquals(sonnetPages.size, reachedSonnet.size)

        assertEquals(fiftyChars, reachedCf.flatMap { it.blocks }.joinToString("") { it.text })
        assertEquals(fiftyChars, reachedGlow.flatMap { it.blocks }.joinToString("") { it.text })
        assertEquals(fiftyChars, reachedSonnet.flatMap { it.blocks }.joinToString("") { it.text })

        val seekTimes = (1000L..8999L step 150L).toList()
        assertEquals(
            seekTimes.map { selectColorFieldShot(cfShots, it) },
            seekTimes.reversed().map { selectColorFieldShot(cfShots, it) }.reversed()
        )
        assertEquals(
            seekTimes.map { selectCollagePage(glowPages, it) },
            seekTimes.reversed().map { selectCollagePage(glowPages, it) }.reversed()
        )
        assertEquals(
            seekTimes.map { selectCollagePage(sonnetPages, it) },
            seekTimes.reversed().map { selectCollagePage(sonnetPages, it) }.reversed()
        )
    }

    @Test
    fun orbitAndClockOverlappingLongLinesAndCameraPanStayStrictlyOnScreenInPortraitAndLandscape() {
        fun timedWordsLine(
            text: String,
            startMs: Long,
            endMs: Long,
            id: String,
            groupId: String
        ): LyricLine {
            val words = text.split(" ")
            val totalChars = words.sumOf { it.length }.coerceAtLeast(1)
            val span = (endMs - startMs).coerceAtLeast(1L)
            var cursor = 0
            var charAcc = 0
            val parts = buildList {
                words.forEachIndexed { idx, w ->
                    val from = cursor
                    val until = from + w.length
                    val pStart = startMs + span * charAcc / totalChars
                    charAcc += w.length
                    val pEnd = if (idx == words.lastIndex) endMs else startMs + span * charAcc / totalChars
                    add(TimedTextPart(from, until, w, startMs = pStart, endMs = pEnd))
                    if (idx < words.lastIndex) {
                        add(TimedTextPart(until, until + 1, " ", startMs = null, endMs = null))
                    }
                    cursor = until + 1
                }
            }
            return LyricLine(
                timeMs = startMs,
                text = text,
                endMs = endMs,
                id = id,
                groupId = groupId,
                role = VocalRole.PRIMARY,
                parts = parts
            )
        }

        val longText1 = "One two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen"
        val longText2 = "Alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron"
        val shortText = "Short line"
        val lines = listOf(
            timedWordsLine(longText1, 1000L, 6500L, "p0", "g0"),
            timedWordsLine(longText2, 3500L, 9500L, "p1", "g1"),
            timedWordsLine(shortText, 10000L, 12000L, "p2", "g2")
        )

        for ((w, h) in listOf(1080f to 2400f, 2400f to 1080f)) {
            // --- 1. Orbit ---
            val orbitFontPx = minOf(w * 0.065f, h * 0.155f) * 1.4f
            val orbitPaint = testPaint(orbitFontPx)
            val orbitWordLines = lines.mapIndexed { i, line ->
                buildPosterWordLine(line, lines.getOrNull(i + 1), orbitPaint, grouping = PosterWordGrouping.FLOW)
            }
            // Frame-by-frame across switch (focus 0 -> focus 1) and transition offsets.
            val checkCases = listOf(
                0 to listOf(1200L, 2500L, 3400L),
                1 to listOf(3600L, 4500L, 5500L, 6490L)
            )
            for ((focusIdx, times) in checkCases) {
                val slots = orbitWordLines.mapIndexed { i, wl ->
                    PosterTrackSlot(i, i, isFocus = i == focusIdx) to wl
                }
                for (pos in times) {
                    val placed = computeOrbitLayout(
                        slots = slots,
                        animatedFocusPos = focusIdx.toFloat(),
                        canvasWidth = w,
                        canvasHeight = h,
                        fontPx = orbitFontPx
                    )
                    val placedFocus = placed.single { it.slot.isFocus }
                    val focusVpLeft = placedFocus.x - placedFocus.viewportWidthPx / 2f
                    val focusVpRight = placedFocus.x + placedFocus.viewportWidthPx / 2f
                    assertTrue("Orbit ${w}x${h} focus vp left ($focusVpLeft) >= 0", focusVpLeft >= -0.5f)
                    assertTrue("Orbit ${w}x${h} focus vp right ($focusVpRight) <= $w", focusVpRight <= w + 0.5f)
                    assertTrue("Orbit ${w}x${h} focus rect inside [0,$w]", placedFocus.rect.left >= -0.5f && placedFocus.rect.right <= w + 0.5f)
                }
            }

            // --- 2. Clock (Scheme A) ---
            val clockFontPx = minOf(w * 0.052f, h * 0.115f) * 1.4f
            val clockPaint = testPaint(clockFontPx)
            val clockLong = buildPosterWordLine(lines[0], lines[1], clockPaint, grouping = PosterWordGrouping.FLOW)
            val clockShort = buildPosterWordLine(lines[2], null, clockPaint, grouping = PosterWordGrouping.FLOW)
            val edgeMargin = maxOf(w * 0.03f, 24f).coerceAtMost(w * 0.2f)

            // Short focus line keeps worldCameraX == 0f across all timestamps.
            for (pos in listOf(10000L, 11000L, 12000L)) {
                assertEquals(0f, computeClockWorldCameraX(clockShort, w, h, clockFontPx, pos), 0.01f)
            }

            // Long focus line starts at 0f and pans smoothly left so sung word & last word stay inside [edgeMargin, w - edgeMargin].
            val camAtStart = computeClockWorldCameraX(clockLong, w, h, clockFontPx, 1000L)
            assertEquals(0f, camAtStart, 0.01f)
            val wheelBaseX = w * 0.30f
            val radius = minOf(h * 0.62f, w * 0.42f)
            val focusBaseAnchorX = wheelBaseX + radius * 1.04f
            val availableScreenWidth = (w - edgeMargin * 2f).coerceAtLeast(clockFontPx * 3f)
            val focusFit = (availableScreenWidth / clockLong.totalWidthPx).coerceIn(0.82f, 1f)
            val scaledWidth = clockLong.totalWidthPx * focusFit
            val lineBaseLeft = maxOf(focusBaseAnchorX - scaledWidth * 0.5f, edgeMargin)
            val visibleSpan = (w - edgeMargin - lineBaseLeft).coerceAtLeast(1f)
            val followThresholdX = maxOf(w * 0.62f, lineBaseLeft + visibleSpan * 0.25f)
                .coerceAtMost(w - edgeMargin - visibleSpan * 0.15f)
            val holdFraction = ((followThresholdX - lineBaseLeft) / visibleSpan).coerceIn(0f, 0.85f)

            var prevCam = camAtStart
            for (pos in 1500L..6500L step 500L) {
                val cam = computeClockWorldCameraX(clockLong, w, h, clockFontPx, pos)
                assertTrue("Clock ${w}x${h} cam ($cam) must stay <= prevCam ($prevCam)", cam <= prevCam + 0.01f)
                prevCam = cam
                val fx = clockLong.readingTimeline.focusXAt(pos, visibleSpan / focusFit, holdFraction = holdFraction)
                val frontierScreen = lineBaseLeft + cam + fx * focusFit
                assertTrue(
                    "Clock ${w}x${h} focus frontier ($frontierScreen) inside [$edgeMargin, ${w - edgeMargin}] at pos=$pos",
                    frontierScreen >= edgeMargin - 0.5f && frontierScreen <= w - edgeMargin + 0.5f
                )
            }
            val camAtEnd = computeClockWorldCameraX(clockLong, w, h, clockFontPx, 6500L)
            val endRightScreen = lineBaseLeft + camAtEnd + scaledWidth
            assertTrue("Clock ${w}x${h} long line end ($endRightScreen) inside [$edgeMargin, ${w - edgeMargin}]", endRightScreen <= w - edgeMargin + 0.5f)
            assertTrue("Clock ${w}x${h} long line must actually pan (camAtEnd=$camAtEnd)", camAtEnd < -50f)

            // Overlapping primary line viewport on Clock (both when main camera == 0f and when panned == -600f).
            for (worldCam in listOf(0f, -600f)) {
                val anchorX = wheelBaseX + worldCam + cos(-24f * PI.toFloat() / 180f) * radius * 0.96f
                val rimScale = 0.55f
                val rotDeg = -24f * 0.85f
                val rotRad = rotDeg * PI.toFloat() / 180f
                for (pos in listOf(3600L, 4500L, 5500L, 6490L)) {
                    val vp = compute2DRotatedLineViewport(
                        wordLine = clockLong,
                        anchorScreenX = anchorX,
                        anchorScreenY = h * 0.5f,
                        rotationDeg = rotDeg,
                        baseScale = rimScale,
                        canvasWidth = w,
                        canvasHeight = h,
                        fontPx = clockFontPx,
                        positionMs = pos
                    )
                    assertTrue("Clock ${w}x${h} overlap vp.screenLeft (${vp.screenLeft}) >= $edgeMargin", vp.screenLeft >= edgeMargin - 0.5f)
                    assertTrue("Clock ${w}x${h} overlap vp.screenRight (${vp.screenRight}) <= ${w - edgeMargin}", vp.screenRight <= w - edgeMargin + 0.5f)
                    assertTrue("Clock ${w}x${h} overlap vp.fitScale (${vp.fitScale}) >= 0.78", vp.fitScale >= 0.779f)

                    val effScale = rimScale * vp.fitScale
                    val fx = clockLong.readingTimeline.focusXAt(pos, vp.localViewportWidth)
                    val frontierScreen = vp.screenLeft + (vp.cameraOffsetX + fx) * effScale * cos(rotRad)
                    assertTrue(
                        "Clock ${w}x${h} overlap frontier ($frontierScreen) inside [${vp.screenLeft}, ${vp.screenRight}]",
                        frontierScreen >= vp.screenLeft - 0.5f && frontierScreen <= vp.screenRight + 0.5f
                    )
                    if (pos >= 6490L) {
                        val lastRight = vp.screenLeft + (vp.cameraOffsetX + clockLong.totalWidthPx) * effScale * cos(rotRad)
                        assertTrue("Clock ${w}x${h} overlap end ($lastRight) <= ${vp.screenRight}", lastRight <= vp.screenRight + 0.5f)
                    }
                }
            }
        }
    }

    @Test
    fun colorFieldGlowAndSonnetHideTopPreviousLineUnlessOverlapping() {
        val overlapLine0 = LyricLine(
            timeMs = 3000L,
            text = "UPPER OVERLAP SWEEP",
            endMs = 4200L,
            id = "p0",
            groupId = "g0",
            role = VocalRole.PRIMARY,
            parts = listOf(TimedTextPart(0, 19, "UPPER OVERLAP SWEEP", startMs = 3000L, endMs = 4200L))
        )
        val centerLine1 = LyricLine(
            timeMs = 3100L,
            text = "CENTER ACTIVE",
            endMs = 4500L,
            id = "p1",
            groupId = "g1",
            role = VocalRole.PRIMARY
        )
        val lateNonOverlap = LyricLine(
            timeMs = 12000L,
            text = "SOLO NON OVERLAPPING",
            endMs = 15000L,
            id = "p2",
            groupId = "g2",
            role = VocalRole.PRIMARY
        )

        val linesState = mutableStateOf(listOf(overlapLine0, centerLine1, lateNonOverlap))
        val styleState = mutableStateOf(PosterLyricStyle.Sonnet)
        val posState = mutableLongStateOf(12500L)
        val timeState = mutableStateOf(12.5f)

        compose.setContent {
            Box(Modifier.size(600.dp, 400.dp)) {
                PosterLyricScene(
                    style = styleState.value,
                    lyrics = linesState.value,
                    currentIndex = 0,
                    position = posState,
                    time = timeState,
                    fallbackTitle = "Title",
                    showTranslation = false,
                    showPronunciation = false,
                    fontWeight = FontWeight.Bold,
                    fontScale = 1.2f,
                    showRuby = false,
                    pronunciationAligned = false,
                    pronunciationBelow = false,
                    fauxWordTimingEnabled = false,
                    lineEndHoldMs = 0
                )
            }
        }

        fun topBandDiffStats(
            style: PosterLyricStyle,
            overlapBmp: Bitmap,
            soloBmp: Bitmap,
            minBrightDelta: Int = 120
        ): Pair<Int, Int> {
            val yStartFrac = if (style == PosterLyricStyle.Sonnet) 0.04f else 0.08f
            val yEndFrac = if (style == PosterLyricStyle.Sonnet) 0.12f else 0.21f
            val yStart = (overlapBmp.height * yStartFrac).toInt()
            val yEnd = (overlapBmp.height * yEndFrac).toInt()
            val xStart = (overlapBmp.width * 0.22f).toInt()
            val xEnd = (overlapBmp.width * 0.78f).toInt()
            var drawnCount = 0
            var maxLitX = -1
            for (y in yStart..yEnd) {
                for (x in xStart..xEnd) {
                    val po = overlapBmp.getPixel(x, y)
                    val ps = soloBmp.getPixel(x, y)
                    val dr = AndroidColor.red(po) - AndroidColor.red(ps)
                    val dg = AndroidColor.green(po) - AndroidColor.green(ps)
                    val db = AndroidColor.blue(po) - AndroidColor.blue(ps)
                    val maxAbs = maxOf(abs(dr), abs(dg), abs(db))
                    if (maxAbs > 25) drawnCount++
                    if ((dr + dg + db) / 3 > minBrightDelta && x > maxLitX) {
                        maxLitX = x
                    }
                }
            }
            return drawnCount to maxLitX
        }

        fun topBandEquals(style: PosterLyricStyle, a: Bitmap, b: Bitmap): Boolean {
            val yStartFrac = if (style == PosterLyricStyle.Sonnet) 0.04f else 0.08f
            val yEndFrac = if (style == PosterLyricStyle.Sonnet) 0.12f else 0.21f
            val yStart = (a.height * yStartFrac).toInt()
            val yEnd = (a.height * yEndFrac).toInt()
            val xStart = (a.width * 0.22f).toInt()
            val xEnd = (a.width * 0.78f).toInt()
            for (y in yStart..yEnd) {
                for (x in xStart..xEnd) {
                    if (a.getPixel(x, y) != b.getPixel(x, y)) return false
                }
            }
            return true
        }

        for (style in listOf(PosterLyricStyle.ColorField, PosterLyricStyle.Glow, PosterLyricStyle.Sonnet)) {
            // 1. Non-overlapping at t=12500ms (centerLine1 ended >7.5s ago so Glow echoes also expired):
            // top band with preceding lines must match solo lateNonOverlap identically (no static previous line drawn).
            styleState.value = style
            linesState.value = listOf(overlapLine0, centerLine1, lateNonOverlap)
            posState.longValue = 12500L
            timeState.value = 12.5f
            compose.waitForIdle()
            val withPreceding = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()

            linesState.value = listOf(lateNonOverlap)
            compose.waitForIdle()
            val solo = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()
            assertTrue("$style must NOT draw static previous line in top band during non-overlapping playback", topBandEquals(style, withPreceding, solo))

            // 2. Overlapping at t=3200ms vs t=4000ms: top band draws and sweeps overlapLine0.
            linesState.value = listOf(centerLine1)
            posState.longValue = 3200L
            timeState.value = 3.2f
            compose.waitForIdle()
            val soloEarlyBmp = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()

            posState.longValue = 4000L
            timeState.value = 4.0f
            compose.waitForIdle()
            val soloLateBmp = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()

            linesState.value = listOf(overlapLine0, centerLine1)
            posState.longValue = 3200L
            timeState.value = 3.2f
            compose.waitForIdle()
            val earlyOverlapBmp = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()
            val (earlyDrawn, earlyMaxLitX) = topBandDiffStats(style, earlyOverlapBmp, soloEarlyBmp)

            posState.longValue = 4000L
            timeState.value = 4.0f
            compose.waitForIdle()
            val lateOverlapBmp = compose.onNodeWithTag("theater-current-lyric").captureToImage().asAndroidBitmap()
            val (lateDrawn, lateMaxLitX) = topBandDiffStats(style, lateOverlapBmp, soloLateBmp)

            assertTrue("$style must draw overlapping previous line in top band (early=$earlyDrawn, late=$lateDrawn)", earlyDrawn > 50 && lateDrawn > 50)
            assertTrue("$style overlapping previous line must sweep rightward (earlyMaxLitX=$earlyMaxLitX -> lateMaxLitX=$lateMaxLitX)", lateMaxLitX > earlyMaxLitX)
        }
    }

    @Test
    fun desktopLyricOutlineColorResolvesAutoAndCustomColors() {
        assertEquals(
            Color.Black.copy(alpha = 0.9f),
            desktopLyricOutlineColor(AndroidColor.WHITE, DesktopLyricSettings.AUTO_OUTLINE)
        )
        assertEquals(
            Color.White.copy(alpha = 0.9f),
            desktopLyricOutlineColor(AndroidColor.BLACK, DesktopLyricSettings.AUTO_OUTLINE)
        )
        assertEquals(
            Color(AndroidColor.RED).copy(alpha = 1f),
            desktopLyricOutlineColor(AndroidColor.WHITE, AndroidColor.RED)
        )
    }

    @Test
    fun drawLitTextRunWithReadabilityShadowRendersShadowPixelsWhenGlowOrOutlineEnabled() {
        val paint = testPaint(64f)
        val text = "Shadow"
        val widthPx = paint.measureText(text)

        fun countNonWhiteShadowPixels(glow: Float, outline: Boolean, progress: Float?): Int {
            val bmp = Bitmap.createBitmap(360, 140, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(AndroidColor.WHITE)
            drawLitTextRun(
                canvas = canvas,
                paint = paint,
                text = text,
                x = 30f,
                baselineY = 95f,
                widthPx = widthPx,
                progress = progress,
                color = Color.White,
                unlit = 0.45f,
                glow = glow,
                outline = outline,
                readabilityShadowColor = Color.Black.copy(alpha = 0.85f),
                readabilityShadowRadiusPx = 8f
            )
            var count = 0
            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    val p = bmp.getPixel(x, y)
                    if (AndroidColor.red(p) < 245 || AndroidColor.green(p) < 245 || AndroidColor.blue(p) < 245) {
                        count++
                    }
                }
            }
            bmp.recycle()
            return count
        }

        val glowMid = countNonWhiteShadowPixels(glow = 10f, outline = false, progress = 0.6f)
        val glowFull = countNonWhiteShadowPixels(glow = 10f, outline = false, progress = 1f)
        val outlineMid = countNonWhiteShadowPixels(glow = 0f, outline = true, progress = 0.6f)
        val outlineStatic = countNonWhiteShadowPixels(glow = 0f, outline = true, progress = null)

        assertTrue("Expected shadow pixels with glow > 0f and partial progress, got $glowMid", glowMid > 40)
        assertTrue("Expected shadow pixels with glow > 0f and full progress, got $glowFull", glowFull > 40)
        assertTrue("Expected shadow pixels with outline = true and partial progress, got $outlineMid", outlineMid > 40)
        assertTrue("Expected shadow pixels with outline = true and static progress, got $outlineStatic", outlineStatic > 40)
    }

    @Test
    fun bottomCompanionHudHidesWhenInvisibleAndDoesNotResurrectPreviousLineAfterInterlude() {
        val paint = testPaint(56f)
        val line0 = LyricLine(1_000L, "First verse", endMs = 4_000L)
        val line1 = LyricLine(15_000L, "After interlude", endMs = 19_000L)
        val wl0 = buildPosterWordLine(line0, paint = paint, grouping = PosterWordGrouping.FLOW)
        val wl1 = buildPosterWordLine(line1, paint = paint, grouping = PosterWordGrouping.FLOW)

        val focusIndexState = mutableIntStateOf(0)
        val wordLineState = mutableStateOf(wl0)
        val translationState = mutableStateOf("Line zero translation")
        val isVisibleState = mutableStateOf(true)
        val posState = mutableLongStateOf(2_000L)
        val alphaState = mutableFloatStateOf(1f)

        compose.setContent {
            Box(Modifier.size(600.dp, 360.dp)) {
                PosterBottomCompanionHud(
                    focusIndex = focusIndexState.intValue,
                    wordLine = wordLineState.value,
                    translation = translationState.value,
                    showTranslation = true,
                    stageInsets = PosterStageInsets(0.08f, 0.11f, 0.10f),
                    position = posState,
                    companionAlpha = alphaState,
                    fontFamily = null,
                    translationFontFamily = null,
                    fontScale = 1f,
                    isVisible = isVisibleState.value
                )
            }
        }

        // 1) Visible on line 0
        compose.waitForIdle()
        compose.onNodeWithText("Line zero translation").assertIsDisplayed()

        // 2) Enter interlude (isVisible = false) -> fades out and removes line 0 completely
        isVisibleState.value = false
        alphaState.floatValue = 0f
        compose.waitForIdle()
        compose.onNodeWithText("Line zero translation").assertDoesNotExist()

        // 3) Exit interlude onto line 1: step through crossfade frames and confirm line 0 NEVER resurrects
        compose.mainClock.autoAdvance = false
        focusIndexState.intValue = 1
        wordLineState.value = wl1
        translationState.value = "Line one translation"
        isVisibleState.value = true
        alphaState.floatValue = 1f
        for (stepMs in listOf(16L, 50L, 110L, 250L)) {
            compose.mainClock.advanceTimeBy(stepMs)
            compose.waitForIdle()
            compose.onNodeWithText("Line zero translation").assertDoesNotExist()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithText("Line one translation").assertIsDisplayed()
        compose.onNodeWithText("Line zero translation").assertDoesNotExist()
    }
}
