package com.ella.music.ui.poster

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as ComposeCanvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import com.ella.music.data.model.VocalRole
import com.ella.music.player.PublishedPlaybackLyrics
import com.ella.music.ui.player.VocalRenderConfig
import org.junit.Assert.assertEquals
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
        assertEquals(listOf(0, 2, 3), hold0.queueIndices)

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
        drawScope.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = ComposeCanvas(androidCanvas),
            size = Size(w.toFloat(), h.toFloat())
        ) {
            drawColorFieldShots(
                active = wordLine,
                position = 3000L,
                seconds = 0f,
                seed = 3,
                paint = paint,
                accent = Color(0xFF4285F4),
                drawBackdrop = true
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
                    horizontalPadding = 6.dp
                )
            }
        }

        for (style in PosterOverlayStyle.entries) {
            overlayStyle.value = style
            compose.waitForIdle()
        }
    }
}
