package com.ella.music.player

import com.ella.music.data.model.toTimedTextParts

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class CrossfadeTransitionMathTest {
    @Test
    fun `outro waits for later vocals even if fade would start in a silent gap`() {
        val lines = listOf(
            LyricLine(1_000L, "first", endMs = 3_000L),
            LyricLine(8_000L, "last", endMs = 8_500L),
            LyricLine(8_500L, "echo", endMs = 9_100L, role = com.ella.music.data.model.VocalRole.BACKGROUND,
                parts = listOf(LyricWord("echo", 8_500L, 9_100L)).toTimedTextParts())
        )
        assertEquals(TransitionHints(fadeStartMs = 9_100L), outroTransitionHints(lines, 10_000L, 3_000L))
        assertEquals(TransitionHints(keepSeamless = true), outroTransitionHints(lines, 9_500L, 3_000L))
        assertEquals(TransitionHints(fadeStartMs = 12_000L), outroTransitionHints(lines, 15_000L, 3_000L))
    }

    @Test
    fun `outro skips overlap when the final word runs to the end`() {
        val line = LyricLine(8_000L, "last", parts = (listOf(LyricWord("last", 8_000L, 10_000L))).toTimedTextParts())
        assertTrue(outroTransitionHints(listOf(line), 10_000L, 4_000L).keepSeamless)
    }


    @Test
    fun `fade follows prebuffered incoming position`() {
        assertEquals(0f, CrossfadeTransitionMath.fadeProgress(0L, 3_000L), 0.0001f)
        assertEquals(0.5f, CrossfadeTransitionMath.fadeProgress(1_500L, 3_000L), 0.0001f)
        assertEquals(1f, CrossfadeTransitionMath.fadeProgress(3_000L, 3_000L), 0.0001f)
        assertEquals(1f, CrossfadeTransitionMath.fadeProgress(3_500L, 3_000L), 0.0001f)
    }

    @Test
    fun `equal power curve is audible early and keeps total power constant`() {
        listOf(0f, 0.2f, 0.4f, 0.5f, 0.8f, 1f).forEach { progress ->
            val gains = CrossfadeTransitionMath.gains(
                progress,
                CrossfadeTransitionMath.CURVE_EQUAL_POWER
            )
            assertEquals(
                1f,
                gains.incoming * gains.incoming + gains.outgoing * gains.outgoing,
                0.0001f
            )
        }
        val twoSecondsIntoFive = CrossfadeTransitionMath.gains(
            0.4f,
            CrossfadeTransitionMath.CURVE_EQUAL_POWER
        )
        assertTrue(twoSecondsIntoFive.incoming > 0.58f)
        assertEquals(sqrt(0.5f), CrossfadeTransitionMath.gains(
            0.5f,
            CrossfadeTransitionMath.CURVE_EQUAL_POWER
        ).incoming, 0.0001f)
    }

    @Test
    fun `six second fade starts immediately instead of staying silent until the end`() {
        val firstSecond = CrossfadeTransitionMath.gains(
            CrossfadeTransitionMath.fadeProgress(1_000L, 6_000L),
            CrossfadeTransitionMath.CURVE_EQUAL_POWER
        )
        val secondSecond = CrossfadeTransitionMath.gains(
            CrossfadeTransitionMath.fadeProgress(2_000L, 6_000L),
            CrossfadeTransitionMath.CURVE_EQUAL_POWER
        )

        assertTrue(firstSecond.incoming > 0.25f)
        assertTrue(secondSecond.incoming >= 0.5f)
        assertTrue(secondSecond.incoming > firstSecond.incoming)
    }

    @Test
    fun `curve modes keep their documented shapes`() {
        val linear = CrossfadeTransitionMath.gains(0.25f, CrossfadeTransitionMath.CURVE_LINEAR)
        assertEquals(0.25f, linear.incoming, 0.0001f)
        assertEquals(0.75f, linear.outgoing, 0.0001f)

        val smooth = CrossfadeTransitionMath.gains(0.25f, CrossfadeTransitionMath.CURVE_SMOOTH)
        assertEquals(0.15625f, smooth.incoming, 0.0001f)
        assertEquals(0.84375f, smooth.outgoing, 0.0001f)

        val flat = CrossfadeTransitionMath.gains(0.25f, CrossfadeTransitionMath.CURVE_FLAT)
        assertEquals(1f, flat.incoming, 0.0001f)
        assertEquals(1f, flat.outgoing, 0.0001f)
    }

    @Test
    fun `adaptive fade keeps outgoing track full during incoming silence`() {
        assertEquals(
            0f,
            CrossfadeTransitionMath.adaptiveProgress(
                timelineProgress = 0.6f,
                outgoingLevel = 0.2f,
                incomingLevel = 0.0001f
            ),
            0.0001f
        )
    }

    @Test
    fun `adaptive fade advances past an outgoing silent tail`() {
        assertEquals(
            0.72f,
            CrossfadeTransitionMath.adaptiveProgress(
                timelineProgress = 0.3f,
                outgoingLevel = 0.0001f,
                incomingLevel = 0.2f
            ),
            0.0001f
        )
        assertEquals(
            0.9f,
            CrossfadeTransitionMath.adaptiveProgress(
                timelineProgress = 0.9f,
                outgoingLevel = 0.0001f,
                incomingLevel = 0.2f
            ),
            0.0001f
        )
    }
}
