package com.ella.music.ui.poster.lyric.scenes

import android.app.Application
import android.graphics.Paint
import android.graphics.RectF
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.TimedTextPart
import com.ella.music.ui.player.VocalRenderConfig
import com.ella.music.ui.poster.lyric.core.PosterTrackSlot
import com.ella.music.ui.poster.lyric.core.PosterWordGrouping
import com.ella.music.ui.poster.lyric.core.buildPosterWordLine
import com.ella.music.ui.poster.lyric.hud.ClockTranslationFitCache
import com.ella.music.ui.poster.lyric.hud.computeClockCompanionHudLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            overlappingPrimaryIndices = emptySet(),
            overlapPush = 0f,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = paint.textSize
        ).associateBy { it.slot.slotIndex }

        val afterPlain = computeOrbitLayout(
            slots = afterSlotsFocusFlipped,
            animatedFocusPos = 0f,
            overlappingPrimaryIndices = emptySet(),
            overlapPush = 0f,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = paint.textSize
        ).associateBy { it.slot.slotIndex }

        val afterOverlap = computeOrbitLayout(
            slots = afterSlotsFocusFlipped,
            animatedFocusPos = 0f,
            overlappingPrimaryIndices = setOf(0),
            overlapPush = 0f,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = paint.textSize
        ).associateBy { it.slot.slotIndex }

        assertEquals(before.keys, afterPlain.keys)
        assertEquals(before.keys, afterOverlap.keys)

        for (slotIdx in before.keys) {
            val b = before.getValue(slotIdx)
            val p = afterPlain.getValue(slotIdx)
            val o = afterOverlap.getValue(slotIdx)
            assertTrue("plain Δx for slot $slotIdx", abs(b.x - p.x) < 1f)
            assertTrue("plain Δy for slot $slotIdx", abs(b.y - p.y) < 1f)
            assertTrue("plain Δscale for slot $slotIdx", abs(b.effectiveScale - p.effectiveScale) < 0.01f)
            assertTrue("plain ΔviewportW for slot $slotIdx", abs(b.viewportWidthPx - p.viewportWidthPx) < 1f)

            assertTrue("overlap Δx for slot $slotIdx", abs(b.x - o.x) < 1f)
            assertTrue("overlap Δy for slot $slotIdx", abs(b.y - o.y) < 1f)
            assertTrue("overlap Δscale for slot $slotIdx", abs(b.effectiveScale - o.effectiveScale) < 0.01f)
            assertTrue("overlap ΔviewportW for slot $slotIdx", abs(b.viewportWidthPx - o.viewportWidthPx) < 1f)
        }
    }

    @Test
    fun orbitOverlapNonIntersectionAndInBoundsPortraitAndLandscape() {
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

            val edgeMargin = canvasW * 0.04f
            for (push in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                val placements = computeOrbitLayout(
                    slots = slots,
                    animatedFocusPos = 2f,
                    overlappingPrimaryIndices = setOf(1),
                    overlapPush = push,
                    canvasWidth = canvasW,
                    canvasHeight = canvasH,
                    fontPx = fontPx
                )
                assertTrue("Expected focus and neighbors placed for ${canvasW}x$canvasH", placements.size >= 3)
                assertTrue("Expected overlapping slot 1 to be placed", placements.any { it.slot.slotIndex == 1 })
                assertTrue("Expected future slot 3 to be placed", placements.any { it.slot.slotIndex == 3 })

                placements.forEach { p ->
                    assertTrue(
                        "left=${p.rect.left} < edgeMargin=$edgeMargin in ${canvasW}x$canvasH",
                        p.rect.left >= edgeMargin - 0.5f
                    )
                    assertTrue(
                        "right=${p.rect.right} > rightBound=${canvasW - edgeMargin} in ${canvasW}x$canvasH",
                        p.rect.right <= canvasW - edgeMargin + 0.5f
                    )
                    assertTrue(
                        "top=${p.rect.top} < 0 in ${canvasW}x$canvasH",
                        p.rect.top >= 0f
                    )
                    assertTrue(
                        "bottom=${p.rect.bottom} > canvasH=$canvasH in ${canvasW}x$canvasH",
                        p.rect.bottom <= canvasH + 0.5f
                    )
                }

                for (i in placements.indices) {
                    for (j in i + 1 until placements.size) {
                        assertFalse(
                            "Overlap intersection at push=$push in ${canvasW}x$canvasH: " +
                                "${placements[i].slot.slotIndex}(${placements[i].rect}) vs " +
                                "${placements[j].slot.slotIndex}(${placements[j].rect})",
                            RectF.intersects(placements[i].rect, placements[j].rect)
                        )
                    }
                }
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
        val overlapConfigs = listOf(
            setOf(0) to 1f,
            emptySet<Int>() to 0f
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

            val edgeMargin = canvasW * 0.04f
            for ((overlapping, overlapPush) in overlapConfigs) {
                var prevSlot0: OrbitSlotPlacement? = null
                var prevSlot1: OrbitSlotPlacement? = null
                for (step in 0..50) {
                    val animatedFocusPos = step * 0.02f
                    val placements = computeOrbitLayout(
                        slots = slots,
                        animatedFocusPos = animatedFocusPos,
                        overlappingPrimaryIndices = overlapping,
                        overlapPush = overlapPush,
                        canvasWidth = canvasW,
                        canvasHeight = canvasH,
                        fontPx = fontPx
                    )

                    val slot0 = placements.firstOrNull { it.slot.slotIndex == 0 }
                    val slot1 = placements.firstOrNull { it.slot.slotIndex == 1 }
                    assertTrue(
                        "Slot 0 dropped at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                        slot0 != null
                    )
                    assertTrue(
                        "Slot 1 dropped at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                        slot1 != null
                    )
                    requireNotNull(slot0)
                    requireNotNull(slot1)

                    placements.forEach { p ->
                        assertTrue(
                            "left=${p.rect.left} < edgeMargin=$edgeMargin at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                            p.rect.left >= edgeMargin - 0.5f
                        )
                        assertTrue(
                            "right=${p.rect.right} > rightBound=${canvasW - edgeMargin} at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                            p.rect.right <= canvasW - edgeMargin + 0.5f
                        )
                        assertTrue(
                            "top=${p.rect.top} < 0 at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                            p.rect.top >= 0f
                        )
                        assertTrue(
                            "bottom=${p.rect.bottom} > canvasH=$canvasH at focusPos=$animatedFocusPos ${canvasW}x$canvasH",
                            p.rect.bottom <= canvasH + 0.5f
                        )
                    }

                    for (i in placements.indices) {
                        for (j in i + 1 until placements.size) {
                            assertFalse(
                                "Intersection at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH: " +
                                    "${placements[i].slot.slotIndex}(${placements[i].rect}) vs " +
                                    "${placements[j].slot.slotIndex}(${placements[j].rect})",
                                RectF.intersects(placements[i].rect, placements[j].rect)
                            )
                        }
                    }

                    val maxStepX = canvasW * 0.02f
                    val maxSmoothStepY = maxOf(canvasH * 0.02f, fontPx * 0.35f)

                    prevSlot0?.let { prev ->
                        val dx = abs(slot0.x - prev.x)
                        val dy = abs(slot0.y - prev.y)
                        assertTrue(
                            "Slot 0 x jump dx=$dx > $maxStepX at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                            dx <= maxStepX
                        )
                        assertTrue(
                            "Slot 0 y jump dy=$dy > $maxSmoothStepY at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                            dy <= maxSmoothStepY
                        )
                    }
                    prevSlot1?.let { prev ->
                        val dx = abs(slot1.x - prev.x)
                        val dy = abs(slot1.y - prev.y)
                        assertTrue(
                            "Slot 1 x jump dx=$dx > $maxStepX at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                            dx <= maxStepX
                        )
                        assertTrue(
                            "Slot 1 y jump dy=$dy > $maxSmoothStepY at focusPos=$animatedFocusPos overlap=$overlapping ${canvasW}x$canvasH",
                            dy <= maxSmoothStepY
                        )
                    }

                    prevSlot0 = slot0
                    prevSlot1 = slot1
                }
            }
        }
    }

    @Test
    fun clockFrame0OverlapTransitionContinuityZeroJump() {
        val canvasW = 1080f
        val canvasH = 2400f
        val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
        val paint = testPaint(fontPx)
        val line = makeLines(1, longText = true).first()
        val wordLine = buildPosterWordLine(line, paint = paint, grouping = PosterWordGrouping.FLOW)

        val wheelX = canvasW * 0.30f
        val wheelY = canvasH * 0.50f
        val radius = minOf(canvasH * 0.62f, canvasW * 0.42f)
        val edgeMargin = maxOf(canvasW * 0.03f, 24f).coerceAtMost(canvasW * 0.2f)
        val focusZoneLeft = wheelX + radius * 0.88f + maxOf(radius * 0.04f, canvasW * 0.015f)
        val availableFocusWidth = (canvasW - edgeMargin - focusZoneLeft).coerceAtLeast(fontPx * 3f)

        val asFocus = computeClockSlotRenderSpec(
            slotIndex = 0,
            wordLine = wordLine,
            animatedFocusPos = 0f,
            isOverlappingPrimary = false,
            wheelX = wheelX,
            wheelY = wheelY,
            radius = radius,
            focusZoneLeft = focusZoneLeft,
            availableFocusWidth = availableFocusWidth,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = fontPx,
            positionMs = 2_000L,
            illumination = 1f
        )

        val frame0Overlap = computeClockSlotRenderSpec(
            slotIndex = 0,
            wordLine = wordLine,
            animatedFocusPos = 0f,
            isOverlappingPrimary = true,
            wheelX = wheelX,
            wheelY = wheelY,
            radius = radius,
            focusZoneLeft = focusZoneLeft,
            availableFocusWidth = availableFocusWidth,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            fontPx = fontPx,
            positionMs = 2_000L,
            illumination = 1f
        )

        assertEquals(1f, asFocus.focusWeight, 1e-4f)
        assertEquals(1f, frame0Overlap.focusWeight, 1e-4f)
        assertTrue(abs(asFocus.screenLeft - frame0Overlap.screenLeft) < 1f)
        assertTrue(abs(asFocus.screenY - frame0Overlap.screenY) < 1f)
        assertTrue(abs(asFocus.rotationDeg - frame0Overlap.rotationDeg) < 0.01f)
        assertTrue(abs(asFocus.effectiveScale - frame0Overlap.effectiveScale) < 0.01f)
        assertTrue(abs(asFocus.localViewportWidth - frame0Overlap.localViewportWidth) < 1f)
        assertTrue(abs(asFocus.cameraOffsetX - frame0Overlap.cameraOffsetX) < 1f)

        // Sweep animatedFocusPos smoothly from 0f..1f via unified computeClockSlotRenderSpec
        var prevSpec: ClockSlotRenderSpec? = null
        for (step in 0..50) {
            val animPos = step * 0.02f
            val spec = computeClockSlotRenderSpec(
                slotIndex = 0,
                wordLine = wordLine,
                animatedFocusPos = animPos,
                wheelX = wheelX,
                wheelY = wheelY,
                radius = radius,
                focusZoneLeft = focusZoneLeft,
                availableFocusWidth = availableFocusWidth,
                canvasWidth = canvasW,
                canvasHeight = canvasH,
                fontPx = fontPx,
                positionMs = 2_000L,
                illumination = 1f
            )
            prevSpec?.let { prev ->
                assertTrue("Clock screenLeft jump at $animPos", abs(spec.screenLeft - prev.screenLeft) < 25f)
                assertTrue("Clock screenY jump at $animPos", abs(spec.screenY - prev.screenY) < 35f)
                assertTrue("Clock rotation jump at $animPos", abs(spec.rotationDeg - prev.rotationDeg) < 1.5f)
                assertTrue("Clock scale jump at $animPos", abs(spec.effectiveScale - prev.effectiveScale) < 0.03f)
            }
            prevSpec = spec
        }
    }

    @Test
    fun clockLandscape2DRotatedOverlapBoundsStayWithinMargins() {
        val canvasW = 2400f
        val canvasH = 1080f
        val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
        val paint = testPaint(fontPx)
        val longLine = LyricLine(
            timeMs = 1_000L,
            endMs = 12_000L,
            text = "A very long landscape lyric line that must rotate cleanly without ever clipping off the top or right edge"
        )
        val wordLine = buildPosterWordLine(longLine, paint = paint, grouping = PosterWordGrouping.FLOW)

        val wheelX = canvasW * 0.30f
        val wheelY = canvasH * 0.50f
        val radius = minOf(canvasH * 0.62f, canvasW * 0.42f)
        val edgeMargin = maxOf(canvasW * 0.03f, 24f).coerceAtMost(canvasW * 0.2f)
        val topMargin = maxOf(canvasH * 0.06f, 36f)
        val bottomMargin = maxOf(canvasH * 0.06f, 36f)
        val focusZoneLeft = wheelX + radius * 0.88f + maxOf(radius * 0.04f, canvasW * 0.015f)
        val availableFocusWidth = (canvasW - edgeMargin - focusZoneLeft).coerceAtLeast(fontPx * 3f)

        for (isOverlap in listOf(false, true)) {
            for (slotIndex in listOf(-1, 0, 1, 2)) {
                val spec = computeClockSlotRenderSpec(
                    slotIndex = slotIndex,
                    wordLine = wordLine,
                    animatedFocusPos = 1f,
                    isOverlappingPrimary = isOverlap,
                    wheelX = wheelX,
                    wheelY = wheelY,
                    radius = radius,
                    focusZoneLeft = focusZoneLeft,
                    availableFocusWidth = availableFocusWidth,
                    canvasWidth = canvasW,
                    canvasHeight = canvasH,
                    fontPx = fontPx,
                    positionMs = 6_000L,
                    illumination = 1f
                )

                val chord = spec.localViewportWidth * spec.effectiveScale
                val theta = spec.rotationDeg * PI.toFloat() / 180f
                val cosT = cos(theta)
                val sinT = sin(theta)
                val upExtent = maxOf(abs(wordLine.bodyAscentPx), wordLine.bodyHeightPx * 0.5f) * spec.effectiveScale
                val downExtent = maxOf(wordLine.bodyDescentPx, wordLine.bodyHeightPx * 0.5f) * spec.effectiveScale

                val corners = listOf(
                    0f to -upExtent,
                    0f to downExtent,
                    chord to -upExtent,
                    chord to downExtent
                )
                for ((u, v) in corners) {
                    val sx = spec.screenLeft + u * cosT - v * sinT
                    val sy = spec.screenY + u * sinT + v * cosT
                    assertTrue("overlap=$isOverlap slot=$slotIndex x=$sx < edgeMargin=$edgeMargin", sx >= edgeMargin - 0.1f)
                    assertTrue("overlap=$isOverlap slot=$slotIndex x=$sx > right=${canvasW - edgeMargin}", sx <= canvasW - edgeMargin + 0.1f)
                    assertTrue("overlap=$isOverlap slot=$slotIndex y=$sy < topMargin=$topMargin", sy >= topMargin - 0.1f)
                    assertTrue("overlap=$isOverlap slot=$slotIndex y=$sy > bottom=${canvasH - bottomMargin}", sy <= canvasH - bottomMargin + 0.1f)
                }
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
    fun clockScreenSpaceCompanionHudLayoutAnchorsAndClamps() {
        val canvasW = 1080f
        val canvasH = 2400f
        val fontPx = minOf(canvasW * 0.052f, canvasH * 0.115f)
        val edgeMargin = maxOf(canvasW * 0.03f, 24f).coerceAtMost(canvasW * 0.2f)
        val radius = minOf(canvasH * 0.62f, canvasW * 0.42f)
        val wheelBaseX = canvasW * 0.30f
        val wheelCenterY = canvasH * 0.50f
        val focusZoneBaseLeft = wheelBaseX + radius * 0.88f + maxOf(radius * 0.04f, canvasW * 0.015f)
        val focusBodyBottomLocal = 42f
        val focusScale = 0.90f

        // 1) worldCameraX = 0f -> anchors at focusZoneBaseLeft
        val atZero = computeClockCompanionHudLayout(
            focusZoneScreenLeft = focusZoneBaseLeft,
            wheelCenterY = wheelCenterY,
            focusBodyBottomLocal = focusBodyBottomLocal,
            focusScale = focusScale,
            canvasWidth = canvasW,
            fontPx = fontPx
        )
        assertEquals(focusZoneBaseLeft, atZero.anchorX, 1e-3f)
        assertEquals(canvasW - edgeMargin - focusZoneBaseLeft, atZero.availableWidth, 1e-3f)
        assertEquals(wheelCenterY + focusBodyBottomLocal * focusScale, atZero.topY, 1e-3f)

        // 2) worldCameraX = -1500f -> clamps cleanly at edgeMargin with full screen width
        val panned = computeClockCompanionHudLayout(
            focusZoneScreenLeft = focusZoneBaseLeft - 1500f,
            wheelCenterY = wheelCenterY,
            focusBodyBottomLocal = focusBodyBottomLocal,
            focusScale = focusScale,
            canvasWidth = canvasW,
            fontPx = fontPx
        )
        assertEquals(edgeMargin, panned.anchorX, 1e-3f)
        assertEquals(canvasW - 2f * edgeMargin, panned.availableWidth, 1e-3f)
        assertEquals(wheelCenterY + focusBodyBottomLocal * focusScale, panned.topY, 1e-3f)
    }
}
