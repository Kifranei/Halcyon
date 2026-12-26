package com.ella.music.ui.poster.lyric.scenes

import android.app.Application
import android.graphics.Paint
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterTrackSlot
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.core.computePosterEdgeMargin
import com.ella.music.ui.poster.lyric.hud.ClockTranslationFitCache
import com.ella.music.ui.poster.lyric.hud.computeClockCompanionHudLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TrackScenesGeometryTest {

    private fun testPaint(sizePx: Float = 72f): Paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = sizePx
            textAlign = Paint.Align.LEFT
        }

    private fun makeLines(count: Int, longText: Boolean = false): List<LyricLine> =
        (0 until count).map { idx ->
            val text = if (longText) {
                "Line $idx stretching comfortably across portrait and landscape viewports with extra words"
            } else {
                "Lyric line number $idx with steady rhythm"
            }
            val start = idx * 3_000L + 1_000L
            val end = start + 2_800L
            LyricLine(
                timeMs = start,
                endMs = end,
                text = text,
                parts = listOf(TimedTextPart(0, text.length, text, startMs = start, endMs = end))
            )
        }

    @Test
    fun orbitFrame0TransitionContinuityZeroJump() {
        val paint = testPaint(70f)
        val lines = makeLines(5, longText = true)
        val wordLines = lines.map { buildPosterWordLine(it, paint = paint, grouping = PosterWordGrouping.FLOW) }

        val beforeSlots = lines.indices.map { idx ->
            PosterTrackSlot(slotIndex = idx, displayLineIndex = idx, isFocus = idx == 0) to wordLines[idx]
        }
        val afterSlotsFocusFlipped = lines.indices.map { idx ->
            PosterTrackSlot(slotIndex = idx, displayLineIndex = idx, isFocus = idx == 1) to wordLines[idx]
        }

        val canvasW = 1080f
        val canvasH = 2400f
        val before = computeOrbitLayout(
            slots = beforeSlots,
            animatedFocusPos = 0f,
            canvasWidth = canvasW,
            canvasHeight = canvasH
        ).associateBy { it.slot.slotIndex }

        val afterFocusFlip = computeOrbitLayout(
            slots = afterSlotsFocusFlipped,
            animatedFocusPos = 0f,
            canvasWidth = canvasW,
            canvasHeight = canvasH
        ).associateBy { it.slot.slotIndex }

        assertEquals(before.keys, afterFocusFlip.keys)

        for (slotIdx in before.keys) {
            val b = before.getValue(slotIdx)
            val p = afterFocusFlip.getValue(slotIdx)
            assertTrue("Δx for slot $slotIdx", abs(b.x - p.x) < 1f)
            assertTrue("Δy for slot $slotIdx", abs(b.y - p.y) < 1f)
            assertTrue("Δscale for slot $slotIdx", abs(b.effectiveScale - p.effectiveScale) < 0.01f)
            assertTrue("ΔviewportW for slot $slotIdx", abs(b.viewportWidthPx - p.viewportWidthPx) < 1f)
        }
    }

    @Test
    fun orbitTiltedEllipseGeometryFocusCenteredAndLineProgressCreeps() {
        val configurations = listOf(
            1080f to 2400f,
            2400f to 1080f
        )
        for ((canvasW, canvasH) in configurations) {
            val fontPx = minOf(canvasW * 0.065f, canvasH * 0.155f)
            val paint = testPaint(fontPx)
            val lines = makeLines(5, longText = true)
            val slots = lines.indices.map { idx ->
                val wl = buildPosterWordLine(
                    line = lines[idx],
                    paint = paint,
                    config = VocalRenderConfig(showRuby = true, showPronunciation = true),
                    grouping = PosterWordGrouping.FLOW
                )
                PosterTrackSlot(slotIndex = idx, displayLineIndex = idx, isFocus = idx == 2) to wl
            }

            val atZero = computeOrbitLayout(
                slots = slots,
                animatedFocusPos = 2f,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                lineProgress = 0f
            )
            // Back-to-front monotonic depth sorting
            for (i in 1 until atZero.size) {
                assertTrue("Placed slots must be sorted by depth", atZero[i].depth >= atZero[i - 1].depth - 1e-5f)
            }
            val byIndex = atZero.associateBy { it.slot.slotIndex }

            val focus = byIndex.getValue(2)
            assertEquals("Focus slot must be horizontally centered in ${canvasW}x$canvasH", canvasW * 0.5f, focus.x, 0.5f)
            assertTrue("Focus viewport must stay within canvas width", focus.x - focus.viewportWidthPx * 0.5f >= 0f && focus.x + focus.viewportWidthPx * 0.5f <= canvasW)
            assertEquals(1f, focus.focusWeight, 1e-4f)

            // Tilted ellipse (-24°): behind slot sits left & lower, ahead slot sits right & higher, both vertically clear of focus
            val prevSlot = byIndex.getValue(1)
            val nextSlot = byIndex.getValue(3)
            assertTrue("Behind slot (${prevSlot.x}) must be left of center", prevSlot.x < canvasW * 0.5f)
            assertTrue("Ahead slot (${nextSlot.x}) must be right of center", nextSlot.x > canvasW * 0.5f)
            assertTrue("Ahead slot (${nextSlot.y}) must sit higher than behind slot (${prevSlot.y})", nextSlot.y < prevSlot.y)
            val focusHalfH = focus.wordLine.bodyHeightPx * focus.effectiveScale * 0.5f
            val nextHalfH = nextSlot.wordLine.bodyHeightPx * nextSlot.effectiveScale * 0.5f
            val prevHalfH = prevSlot.wordLine.bodyHeightPx * prevSlot.effectiveScale * 0.5f
            assertTrue("Ahead slot must clear focus vertically in ${canvasW}x$canvasH", nextSlot.y + nextHalfH <= focus.y - focusHalfH + 1f)
            assertTrue("Behind slot must clear focus vertically in ${canvasW}x$canvasH", prevSlot.y - prevHalfH >= focus.y + focusHalfH - 1f)

            // Smooth intra-line lineProgress creep (0f -> 1f) advances ellipse without jumps
            var prevMap = byIndex
            for (step in 1..20) {
                val p = step / 20f
                val currMap = computeOrbitLayout(
                    slots = slots,
                    animatedFocusPos = 2f,
                    canvasWidth = canvasW,
                    canvasHeight = canvasH,
                    lineProgress = p
                ).associateBy { it.slot.slotIndex }
                val currNext = currMap.getValue(3)
                val prevNext = prevMap.getValue(3)
                assertTrue(
                    "Intra-line creep should move ahead slot smoothly toward center (${prevNext.x} -> ${currNext.x})",
                    currNext.x < prevNext.x && abs(currNext.x - prevNext.x) < canvasW * 0.03f
                )
                prevMap = currMap
            }
        }
    }

    @Test
    fun orbitFullTransitionSweepNeverDropsIncomingOrOutgoingFocusSlot() {
        val longLine54Cjk = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯辰巳午未申酉戌亥春夏秋冬东西南北风花雪月天地人和山川湖海日月"
        assertEquals(54, longLine54Cjk.length)
        val rawTexts = listOf(
            longLine54Cjk,
            "第二主唱短句",
            "第三句歌词继续稳步推进",
            "第四句歌词在轨道右侧等待",
            "第五句歌词留在远处边缘"
        )
        val lines = rawTexts.mapIndexed { idx, text ->
            val start = idx * 3_000L + 1_000L
            val end = if (idx == 0) 6_000L else start + 2_800L
            LyricLine(
                timeMs = start,
                endMs = end,
                text = text,
                parts = listOf(TimedTextPart(0, text.length, text, startMs = start, endMs = end))
            )
        }

        val configurations = listOf(
            1080f to 2400f,
            2400f to 1080f
        )

        for ((canvasW, canvasH) in configurations) {
            val fontPx = minOf(canvasW * 0.065f, canvasH * 0.155f)
            val paint = testPaint(fontPx)
            val slots = lines.indices.map { idx ->
                val wl = buildPosterWordLine(
                    line = lines[idx],
                    nextLine = lines.getOrNull(idx + 1),
                    paint = paint,
                    grouping = PosterWordGrouping.FLOW
                )
                PosterTrackSlot(slotIndex = idx, displayLineIndex = idx, isFocus = idx == 1) to wl
            }

            var prevSlot0: OrbitSlotPlacement? = null
            var prevSlot1: OrbitSlotPlacement? = null
            for (step in 0..50) {
                val animatedFocusPos = step * 0.02f
                val placements = computeOrbitLayout(
                    slots = slots,
                    animatedFocusPos = animatedFocusPos,
                    canvasWidth = canvasW,
                    canvasHeight = canvasH
                )

                val slot0 = placements.firstOrNull { it.slot.slotIndex == 0 }
                val slot1 = placements.firstOrNull { it.slot.slotIndex == 1 }
                assertTrue("Slot 0 dropped at focusPos=$animatedFocusPos ${canvasW}x$canvasH", slot0 != null)
                assertTrue("Slot 1 dropped at focusPos=$animatedFocusPos ${canvasW}x$canvasH", slot1 != null)
                requireNotNull(slot0)
                requireNotNull(slot1)

                if (step == 0) {
                    assertEquals(canvasW * 0.5f, slot0.x, 0.5f)
                    assertTrue(slot0.x - slot0.viewportWidthPx * 0.5f >= 0f && slot0.x + slot0.viewportWidthPx * 0.5f <= canvasW)
                }
                if (step == 50) {
                    assertEquals(canvasW * 0.5f, slot1.x, 0.5f)
                    assertTrue(slot1.x - slot1.viewportWidthPx * 0.5f >= 0f && slot1.x + slot1.viewportWidthPx * 0.5f <= canvasW)
                }

                val maxStepX = canvasW * 0.03f
                val maxSmoothStepY = maxOf(canvasH * 0.025f, fontPx * 0.35f)

                prevSlot0?.let { prev ->
                    val dx = abs(slot0.x - prev.x)
                    val dy = abs(slot0.y - prev.y)
                    assertTrue(
                        "Slot 0 x jump dx=$dx > $maxStepX at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                        dx <= maxStepX
                    )
                    assertTrue(
                        "Slot 0 y jump dy=$dy > $maxSmoothStepY at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                        dy <= maxSmoothStepY
                    )
                    assertTrue(
                        "Slot 0 scale jump at focusPos=$animatedFocusPos",
                        abs(slot0.effectiveScale - prev.effectiveScale) <= 0.03f
                    )
                    assertTrue(
                        "Slot 0 depth must recede smoothly (${prev.depth} -> ${slot0.depth}) at $animatedFocusPos",
                        slot0.depth <= prev.depth + 1e-4f
                    )
                }
                prevSlot1?.let { prev ->
                    val dx = abs(slot1.x - prev.x)
                    val dy = abs(slot1.y - prev.y)
                    assertTrue(
                        "Slot 1 x jump dx=$dx > $maxStepX at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                        dx <= maxStepX
                    )
                    assertTrue(
                        "Slot 1 y jump dy=$dy > $maxSmoothStepY at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                        dy <= maxSmoothStepY
                    )
                    assertTrue(
                        "Slot 1 scale jump at focusPos=$animatedFocusPos",
                        abs(slot1.effectiveScale - prev.effectiveScale) <= 0.03f
                    )
                    assertTrue(
                        "Slot 1 depth must approach smoothly (${prev.depth} -> ${slot1.depth}) at $animatedFocusPos",
                        slot1.depth >= prev.depth - 1e-4f
                    )
                }

                prevSlot0 = slot0
                prevSlot1 = slot1
            }
        }
    }

    @Test
    fun clockShortLineCentersLongLinePansAndMidTransitionIsContinuous() {
        for ((canvasW, canvasH) in listOf(2400f to 1080f, 1080f to 2400f)) {
            val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
            val paint = testPaint(fontPx)
            val edgeMargin = computePosterEdgeMargin(canvasW)
            val wheelBaseX = canvasW * 0.30f
            val wheelY = canvasH * 0.50f
            val radius = minOf(canvasH * 0.62f, canvasW * 0.42f)

            // 1) Short line: stays unpanned inside horizontal margins with zero edge fade
            val shortLine = LyricLine(
                timeMs = 1_000L,
                endMs = 4_000L,
                text = "Short line",
                parts = listOf(TimedTextPart(0, 10, "Short line", startMs = 1_000L, endMs = 4_000L))
            )
            val shortWl = buildPosterWordLine(shortLine, paint = paint, grouping = PosterWordGrouping.FLOW)
            for (pos in listOf(1_000L, 2_500L, 4_000L)) {
                assertEquals(0f, computeClockWorldCameraX(shortWl, canvasW, canvasH, fontPx, pos), 0.01f)
            }
            val shortSpec = computeClockSlotRenderSpec(
                slotIndex = 0,
                wordLine = shortWl,
                animatedFocusPos = 0f,
                wheelX = wheelBaseX,
                wheelY = wheelY,
                radius = radius,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                fontPx = fontPx,
                illumination = 1f
            )
            assertEquals(1f, shortSpec.focusWeight, 1e-4f)
            assertFalse(shortSpec.isRimPlainText)
            assertTrue("Short line center (${shortSpec.centerX}) should sit right of wheel center", shortSpec.centerX > wheelBaseX)
            assertTrue("Short line must fit within horizontal margins", shortSpec.screenLeft >= edgeMargin - 0.5f && shortSpec.screenLeft + shortWl.totalWidthPx * shortSpec.effectiveScale <= canvasW - edgeMargin + 0.5f)
            assertEquals(0f, shortSpec.fadeLeftPx, 1e-4f)
            assertEquals(0f, shortSpec.fadeRightPx, 1e-4f)

            // 2) Long line: starts at >= edgeMargin, pans smoothly via worldCameraX so final words enter screen
            val longText = "One two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen eighteen"
            val longLine = LyricLine(
                timeMs = 1_000L,
                endMs = 9_000L,
                text = longText,
                parts = listOf(TimedTextPart(0, longText.length, longText, startMs = 1_000L, endMs = 9_000L))
            )
            val longWl = buildPosterWordLine(longLine, paint = paint, grouping = PosterWordGrouping.FLOW)
            val camStart = computeClockWorldCameraX(longWl, canvasW, canvasH, fontPx, 1_000L)
            val camMid = computeClockWorldCameraX(longWl, canvasW, canvasH, fontPx, 5_000L)
            val camEnd = computeClockWorldCameraX(longWl, canvasW, canvasH, fontPx, 9_000L)
            assertEquals(0f, camStart, 0.01f)
            assertTrue("Long line must pan left in ${canvasW}x$canvasH (camEnd=$camEnd)", camEnd < -50f)
            assertTrue("Mid pan ($camMid) must lie between start ($camStart) and end ($camEnd)", camMid <= camStart && camMid >= camEnd)

            val longStartSpec = computeClockSlotRenderSpec(
                slotIndex = 0,
                wordLine = longWl,
                animatedFocusPos = 0f,
                wheelX = wheelBaseX + camStart,
                wheelY = wheelY,
                radius = radius,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                fontPx = fontPx,
                illumination = 1f
            )
            assertTrue("Long line start screenLeft (${longStartSpec.screenLeft}) >= edgeMargin ($edgeMargin)", longStartSpec.screenLeft >= edgeMargin - 0.5f)

            val longEndSpec = computeClockSlotRenderSpec(
                slotIndex = 0,
                wordLine = longWl,
                animatedFocusPos = 0f,
                wheelX = wheelBaseX + camEnd,
                wheelY = wheelY,
                radius = radius,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                fontPx = fontPx,
                illumination = 1f
            )
            val finalWordRight = longEndSpec.screenLeft + longWl.totalWidthPx * longEndSpec.effectiveScale
            assertTrue(
                "Long line final word right ($finalWordRight) must enter screen <= ${canvasW - edgeMargin}",
                finalWordRight <= canvasW - edgeMargin + 0.5f
            )

            // 3) Mid-transition frames (focusWeight in (0, 1)) sweep continuously without jump
            var prevSpec: ClockSlotRenderSpec? = null
            for (step in 0..50) {
                val animPos = step * 0.02f
                val spec = computeClockSlotRenderSpec(
                    slotIndex = 0,
                    wordLine = longWl,
                    animatedFocusPos = animPos,
                    wheelX = wheelBaseX,
                    wheelY = wheelY,
                    radius = radius,
                    canvasWidth = canvasW,
                    canvasHeight = canvasH,
                    fontPx = fontPx,
                    illumination = 1f
                )
                if (step in 5..45) {
                    assertTrue("Expected intermediate focusWeight at step $step", spec.focusWeight > 0f && spec.focusWeight < 1f)
                }
                if (step == 50) {
                    assertTrue("Rim neighbor at offset=-1 must render as plain rim text", spec.isRimPlainText)
                }
                prevSpec?.let { prev ->
                    assertTrue("Clock centerX jump at $animPos in ${canvasW}x$canvasH", abs(spec.centerX - prev.centerX) < 40f)
                    assertTrue("Clock screenY jump at $animPos in ${canvasW}x$canvasH", abs(spec.screenY - prev.screenY) < 35f)
                    assertTrue("Clock rotation jump at $animPos in ${canvasW}x$canvasH", abs(spec.rotationDeg - prev.rotationDeg) < 1.5f)
                    assertTrue("Clock scale jump at $animPos in ${canvasW}x$canvasH", abs(spec.effectiveScale - prev.effectiveScale) < 0.03f)
                }
                prevSpec = spec
            }
        }
    }

    @Test
    fun clockLandscape2DRotatedViewportClipStaysWithinHorizontalMargins() {
        val canvasW = 2400f
        val canvasH = 1080f
        val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
        val paint = testPaint(fontPx)
        val longLine = LyricLine(
            timeMs = 1_000L,
            endMs = 12_000L,
            text = "A very long landscape lyric line that must rotate cleanly without leaking past horizontal margins"
        )
        val wordLine = buildPosterWordLine(longLine, paint = paint, grouping = PosterWordGrouping.FLOW)

        val wheelX = canvasW * 0.30f
        val wheelY = canvasH * 0.50f
        val radius = minOf(canvasH * 0.62f, canvasW * 0.42f)
        val edgeMargin = computePosterEdgeMargin(canvasW)

        for (animPos in listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f)) {
            val spec = computeClockSlotRenderSpec(
                slotIndex = 1,
                wordLine = wordLine,
                animatedFocusPos = animPos,
                wheelX = wheelX,
                wheelY = wheelY,
                radius = radius,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                fontPx = fontPx,
                illumination = 1f
            )
            assertFalse("Mid-transition slot at animPos=$animPos should use clipped viewport path", spec.isRimPlainText)

            val theta = spec.rotationDeg * PI.toFloat() / 180f
            val cosT = cos(theta)
            val sinT = sin(theta)
            val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * spec.effectiveScale
            val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * spec.effectiveScale
            val uLeft = spec.localViewportLeft * spec.effectiveScale
            val uRight = spec.localViewportRight * spec.effectiveScale

            val corners = listOf(
                uLeft to -upExtent,
                uLeft to downExtent,
                uRight to -upExtent,
                uRight to downExtent
            )
            for ((u, v) in corners) {
                val sx = spec.centerX + u * cosT - v * sinT
                assertTrue("animPos=$animPos x=$sx < edgeMargin=$edgeMargin", sx >= edgeMargin - 0.2f)
                assertTrue("animPos=$animPos x=$sx > right=${canvasW - edgeMargin}", sx <= canvasW - edgeMargin + 0.2f)
            }
        }
    }

    @Test
    fun clockTranslationFitCacheWrapsLongTextIntoTwoLinesAndCachesByBucket() {
        val cache = ClockTranslationFitCache()
        val paint = testPaint(28f)
        val longTranslation = "A fairly long translation sentence that should wrap cleanly onto two lines inside the Clock companion slot"
        val maxWidthPx = 420f

        val first = cache.wrapOrGet(longTranslation, paint, maxWidthPx)
        assertEquals(2, first.lines.size)
        assertEquals(1f, first.scale, 1e-4f)
        first.lines.forEach { lineText ->
            assertTrue(
                "Wrapped line '$lineText' width (${paint.measureText(lineText)}) exceeded maxWidthPx=$maxWidthPx",
                paint.measureText(lineText) <= maxWidthPx + 0.5f
            )
        }

        // Same integer bucket (420.4f -> 420) and textSize returns cached Metrics instance without re-measuring.
        val second = cache.wrapOrGet(longTranslation, paint, 420.4f)
        assertSame(first, second)

        // Different width bucket produces a fresh measurement within the narrower bound.
        val narrower = cache.wrapOrGet(longTranslation, paint, 280f)
        assertEquals(280, narrower.maxWidthBucket)
        assertEquals(2, narrower.lines.size)
        narrower.lines.forEach { lineText ->
            assertTrue(paint.measureText(lineText) <= 280f + 0.5f)
        }
    }

    @Test
    fun clockScreenSpaceCompanionHudLayoutCentersWithinSafeMargins() {
        val canvasW = 1080f
        val canvasH = 2400f
        val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
        val wheelCenterY = canvasH * 0.50f
        val focusBodyBottomLocal = 42f
        val focusScale = 0.90f

        val atCenter = computeClockCompanionHudLayout(
            focusCenterScreenX = 760f,
            wheelCenterY = wheelCenterY,
            focusBodyBottomLocal = focusBodyBottomLocal,
            focusScale = focusScale,
            canvasWidth = canvasW,
            fontPx = fontPx
        )
        assertTrue(atCenter.anchorX > 0f)
        assertEquals(canvasW - 2f * atCenter.anchorX, atCenter.availableWidth, 1e-3f)
        assertEquals(760f, atCenter.centerX, 1e-3f)
        assertTrue(atCenter.topY > wheelCenterY)

        val pannedLeft = computeClockCompanionHudLayout(
            focusCenterScreenX = -500f,
            wheelCenterY = wheelCenterY,
            focusBodyBottomLocal = focusBodyBottomLocal,
            focusScale = focusScale,
            canvasWidth = canvasW,
            fontPx = fontPx
        )
        assertEquals(pannedLeft.anchorX, pannedLeft.centerX, 1e-3f)

        val pannedRight = computeClockCompanionHudLayout(
            focusCenterScreenX = canvasW + 500f,
            wheelCenterY = wheelCenterY,
            focusBodyBottomLocal = focusBodyBottomLocal,
            focusScale = focusScale,
            canvasWidth = canvasW,
            fontPx = fontPx
        )
        assertEquals(pannedRight.anchorX + pannedRight.availableWidth, pannedRight.centerX, 1e-3f)
    }

    @Test
    fun clockCompanionRetainedHolderDoesNotResurrectHiddenOutgoingLine() {
        val paint = testPaint(56f)
        val lines = makeLines(3)
        val wl0 = buildPosterWordLine(lines[0], paint = paint, grouping = PosterWordGrouping.FLOW)
        val wl1 = buildPosterWordLine(lines[1], paint = paint, grouping = PosterWordGrouping.FLOW)
        val wl2 = buildPosterWordLine(lines[2], paint = paint, grouping = PosterWordGrouping.FLOW)

        val holder = ClockCompanionRetainedHolder()
        holder.syncInitial(focusIndex = 0, wordLine = wl0, translation = "Trans 0")

        // 1) Normal switch while companion is visible (exitAlpha = 1f) captures outgoing for smooth crossfade
        assertTrue(holder.onFocusChanged(newFocusIndex = 1, newWordLine = wl1, newTranslation = "Trans 1", exitAlpha = 1f))
        assertSame(wl0, holder.outgoingWordLine)
        assertEquals("Trans 0", holder.outgoingTranslation)
        assertEquals(1f, holder.outgoingStartAlpha, 1e-4f)
        holder.clearOutgoing()
        assertNull(holder.outgoingWordLine)
        assertEquals(0f, holder.outgoingStartAlpha, 1e-4f)

        // 2) Post-interlude switch while companion was faded out (exitAlpha <= 0.01f) must NOT resurrect outgoing
        assertTrue(holder.onFocusChanged(newFocusIndex = 2, newWordLine = wl2, newTranslation = "Trans 2", exitAlpha = 0.005f))
        assertNull(holder.outgoingWordLine)
        assertNull(holder.outgoingTranslation)
        assertEquals(0f, holder.outgoingStartAlpha, 1e-4f)
        assertSame(wl2, holder.currentWordLine)
        assertEquals("Trans 2", holder.currentTranslation)

        // 3) Opening (-1) -> first primary (0) never captures outgoing even if alpha were non-zero
        val openingHolder = ClockCompanionRetainedHolder()
        openingHolder.syncInitial(focusIndex = -1, wordLine = null, translation = null)
        assertTrue(openingHolder.onFocusChanged(newFocusIndex = 0, newWordLine = wl0, newTranslation = "Trans 0", exitAlpha = 1f))
        assertNull(openingHolder.outgoingWordLine)
        assertEquals(0f, openingHolder.outgoingStartAlpha, 1e-4f)
    }

    @Test
    fun clockCompanionFirstDrawFrameBeforeLaunchedEffectNeverFlashesNewLine() {
        val paint = testPaint(56f)
        val lines = makeLines(3)
        val wl0 = buildPosterWordLine(lines[0], paint = paint, grouping = PosterWordGrouping.FLOW)
        val wl1 = buildPosterWordLine(lines[1], paint = paint, grouping = PosterWordGrouping.FLOW)
        val wl2 = buildPosterWordLine(lines[2], paint = paint, grouping = PosterWordGrouping.FLOW)

        val holder = ClockCompanionRetainedHolder()
        holder.syncInitial(focusIndex = 0, wordLine = wl0, translation = "Trans 0")

        // 1) Normal switch (0 -> 1) BEFORE LaunchedEffect runs onFocusChanged: crossfadeProgress is still 1f.
        //    First draw frame must keep drawing line 0 as outgoing and MUST NOT flash line 1.
        val preEffectNormal = holder.resolveDrawState(
            safeFocusIndex = 1,
            focusWordLine = wl1,
            focusTranslation = "Trans 1",
            companionAlpha = 1f,
            crossfadeProgress = 1f
        )
        assertSame(wl0, preEffectNormal.outgoingWordLine)
        assertEquals("Trans 0", preEffectNormal.outgoingTranslation)
        assertEquals(1f, preEffectNormal.outgoingAlpha, 1e-4f)
        assertNull(preEffectNormal.incomingWordLine)
        assertEquals(0f, preEffectNormal.incomingAlpha, 1e-4f)

        // After LaunchedEffect commits focus change and snaps crossfade to 0f -> smooth crossfade 0 -> 1.
        assertTrue(holder.onFocusChanged(newFocusIndex = 1, newWordLine = wl1, newTranslation = "Trans 1", exitAlpha = 1f))
        val atCrossfadeStart = holder.resolveDrawState(
            safeFocusIndex = 1,
            focusWordLine = wl1,
            focusTranslation = "Trans 1",
            companionAlpha = 1f,
            crossfadeProgress = 0f
        )
        assertSame(wl0, atCrossfadeStart.outgoingWordLine)
        assertEquals(1f, atCrossfadeStart.outgoingAlpha, 1e-4f)
        assertNull(atCrossfadeStart.incomingWordLine)

        val atCrossfadeMid = holder.resolveDrawState(
            safeFocusIndex = 1,
            focusWordLine = wl1,
            focusTranslation = "Trans 1",
            companionAlpha = 1f,
            crossfadeProgress = 0.5f
        )
        assertSame(wl0, atCrossfadeMid.outgoingWordLine)
        assertEquals(0.5f, atCrossfadeMid.outgoingAlpha, 1e-4f)
        assertSame(wl1, atCrossfadeMid.incomingWordLine)
        assertEquals("Trans 1", atCrossfadeMid.incomingTranslation)
        assertEquals(0.5f, atCrossfadeMid.incomingAlpha, 1e-4f)
        holder.clearOutgoing()

        // 2) Post-interlude switch (1 -> 2) BEFORE LaunchedEffect runs while companionAlpha == 0f:
        //    neither old line 1 nor new line 2 may flash.
        val preEffectInterlude = holder.resolveDrawState(
            safeFocusIndex = 2,
            focusWordLine = wl2,
            focusTranslation = "Trans 2",
            companionAlpha = 0f,
            crossfadeProgress = 1f
        )
        assertNull(preEffectInterlude.outgoingWordLine)
        assertEquals(0f, preEffectInterlude.outgoingAlpha, 1e-4f)
        assertNull(preEffectInterlude.incomingWordLine)
        assertEquals(0f, preEffectInterlude.incomingAlpha, 1e-4f)
    }

    @Test
    fun clockAndOrbitUnlitStayContinuousAcrossFocusWeightHandoff() {
        // Plain rim/orbit draw uses full alpha (effective unlit = 1f) at low focusWeight.
        // Entering the sweep path just past the threshold must stay continuous (< 2% delta)
        // and settle monotonically to a dimmed unsung level at full focus.
        val clockJustAbove = computeClockSlotUnlit(0.021f)
        assertTrue("Clock unlit near handoff ($clockJustAbove) must stay near 1f", abs(1f - clockJustAbove) < 0.02f)
        assertEquals(1f, computeClockSlotUnlit(0f), 1e-4f)
        assertTrue("Clock focus unlit must be visibly dimmed", computeClockSlotUnlit(1f) in 0.20f..0.60f)

        val orbitJustAbove = computeOrbitSlotUnlit(0.021f)
        assertTrue("Orbit unlit near handoff ($orbitJustAbove) must stay near 1f", abs(1f - orbitJustAbove) < 0.02f)
        assertEquals(1f, computeOrbitSlotUnlit(0f), 1e-4f)
        assertTrue("Orbit focus unlit must be visibly dimmed", computeOrbitSlotUnlit(1f) in 0.20f..0.60f)

        var prevClock = computeClockSlotUnlit(0f)
        var prevOrbit = computeOrbitSlotUnlit(0f)
        for (step in 1..50) {
            val w = step / 50f
            val c = computeClockSlotUnlit(w)
            val o = computeOrbitSlotUnlit(w)
            assertTrue("Clock unlit must decrease smoothly at w=$w ($prevClock -> $c)", c <= prevClock + 1e-6f)
            assertTrue("Orbit unlit must decrease smoothly at w=$w ($prevOrbit -> $o)", o <= prevOrbit + 1e-6f)
            prevClock = c
            prevOrbit = o
        }
    }
}
