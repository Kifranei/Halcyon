package com.ella.music.ui.player

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SweepAndFauxTimingTest {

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

    @Test
    fun zeroDurationRubySyllableDoesNotShiftFollowingSyllableTiming() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xml:lang="zh"><body><div>
            <p begin="18s" end="24s"><span begin="18s" end="23s" tts:ruby="container"><span tts:ruby="base">今日</span><span tts:ruby="text" begin="18s" end="18s">きょ</span><span tts:ruby="text" begin="22s" end="23s">う</span></span><span begin="23s" end="24s">へ</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        val style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f, showRuby = true)
        val layout = LyricLayoutEngine.layoutVocal(line, maxWidthPx = 400f, style = style, measurer = fixedMeasurer)

        for (faux in listOf(false, true)) {
            val sweep = LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = faux)
            val rubySegs = sweep.ruby!!.segments.associateBy { it.runIndex }

            val kyo = rubySegs[0]
            val u = rubySegs[1]
            assertNotNull("Expected runIndex 0 segment for きょ (faux=$faux)", kyo)
            assertNotNull("Expected runIndex 1 segment for う (faux=$faux)", u)

            // きょ is zero-duration at 18000ms: dark before, instantly full at/after 18000ms.
            assertEquals(0f, kyo!!.fraction(17_999L), 0.001f)
            assertEquals(1f, kyo.fraction(18_000L), 0.001f)
            assertEquals(1f, kyo.fraction(20_567L), 0.001f)

            // う stays on its real 22000..23000 interval.
            assertEquals(0f, u!!.fraction(20_567L), 0.001f)
            assertEquals(0.805f, u.fraction(22_805L), 0.01f)
            assertEquals(1f, u.fraction(23_000L), 0.001f)
        }
    }

    @Test
    fun untimedRubyFollowsFauxSwitchIndependentlyOfWordTimedBody() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xml:lang="zh"><body><div>
            <p begin="19s" end="25s"><span begin="19s" end="24s" tts:ruby="container"><span tts:ruby="base">明日</span><span tts:ruby="text">あした</span></span><span begin="24s" end="25s">へ</span></p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        val style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f, showRuby = true)
        val layout = LyricLayoutEngine.layoutVocal(line, maxWidthPx = 400f, style = style, measurer = fixedMeasurer)

        val sweepOff = LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = false)
        assertTrue("Body still sweeps with faux OFF", sweepOff.body.segments.isNotEmpty())
        assertTrue("Untimed Ruby must stay static with faux OFF", sweepOff.ruby!!.segments.isEmpty())
        assertEquals(1, sweepOff.ruby.staticBounds.size)

        val sweepOn = LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = true)
        val rubySeg = sweepOn.ruby!!.segments.single()
        assertEquals(0, rubySeg.runIndex)
        assertEquals(19_000.0, rubySeg.fromMs, 0.1)
        assertEquals(24_000.0, rubySeg.untilMs, 0.1)
        assertEquals(0.5f, rubySeg.fraction(21_500L), 0.01f)
    }

    @Test
    fun lineTimedBodyWithRealTimedRubyKeepsRubyAndItsTimestampsAcrossFauxToggle() {
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = "明日へ",
            parts = listOf(
                TimedTextPart(
                    from = 0,
                    until = 2,
                    text = "明日",
                    startMs = null,
                    endMs = null,
                    ruby = listOf(
                        LyricRubyPart("あ", 1_500L, 2_000L),
                        LyricRubyPart("し", 2_000L, 2_500L),
                        LyricRubyPart("た", 2_500L, 3_000L)
                    )
                ),
                TimedTextPart(from = 2, until = 3, text = "へ", startMs = null, endMs = null)
            ),
            hasExplicitWordTiming = false,
            hasExplicitRuby = true
        )
        val style = LyricRenderStyle(primarySizeSp = 20f, fontScale = 1f, showRuby = true)

        // Faux OFF: body is static, Ruby still sweeps at its authored syllable times.
        val layoutOff = LyricLayoutEngine.layoutVocal(line, maxWidthPx = 400f, style = style, measurer = fixedMeasurer)
        val sweepOff = LyricLayoutEngine.buildSweepPlan(line, layoutOff, fauxWordTimingEnabled = false)
        assertTrue("Line-timed body must stay static with faux OFF", sweepOff.body.segments.isEmpty())
        val rubyOff = sweepOff.ruby!!.segments.associateBy { it.runIndex }
        assertEquals(1_500.0, rubyOff[0]!!.fromMs, 0.1)
        assertEquals(2_000.0, rubyOff[0]!!.untilMs, 0.1)
        assertEquals(2_500.0, rubyOff[2]!!.fromMs, 0.1)
        assertEquals(3_000.0, rubyOff[2]!!.untilMs, 0.1)

        // Faux ON: body synthesizes faux timing WITHOUT dropping Ruby or overwriting syllable times.
        val fauxLine = line.withPlayerFauxWordTiming()
        assertTrue(fauxLine.hasExplicitWordTiming)
        assertEquals(3, fauxLine.parts[0].ruby.size)
        assertEquals(1_500L, fauxLine.parts[0].ruby[0].startMs)
        val layoutOn = LyricLayoutEngine.layoutVocal(fauxLine, maxWidthPx = 400f, style = style, measurer = fixedMeasurer)
        val sweepOn = LyricLayoutEngine.buildSweepPlan(fauxLine, layoutOn, fauxWordTimingEnabled = true)
        assertEquals(2, sweepOn.body.segments.size)
        val rubyOn = sweepOn.ruby!!.segments.associateBy { it.runIndex }
        assertEquals(1_500.0, rubyOn[0]!!.fromMs, 0.1)
        assertEquals(2_000.0, rubyOn[0]!!.untilMs, 0.1)
        assertEquals(2_500.0, rubyOn[2]!!.fromMs, 0.1)
        assertEquals(3_000.0, rubyOn[2]!!.untilMs, 0.1)
    }

    @Test
    fun untimedSeparatePronunciationFollowsBodyProgressAndPauses() {
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 6_000L,
            text = "甲乙",
            parts = listOf(
                TimedTextPart(from = 0, until = 1, text = "甲", startMs = 1_000L, endMs = 2_000L),
                TimedTextPart(from = 1, until = 2, text = "乙", startMs = 4_000L, endMs = 6_000L)
            ),
            hasExplicitWordTiming = true,
            pronunciationTrack = SelectedCompanionTrack(text = "kou otsu")
        )
        // Before start
        assertEquals(0f, vocalBodySungCharFraction(line, 500L), 0.001f)
        // Mid first word (1500ms -> 0.5 of 1/2 = 0.25)
        assertEquals(0.25f, vocalBodySungCharFraction(line, 1_500L), 0.001f)
        // Pause between 2000ms and 4000ms stays frozen at 0.5
        assertEquals(0.5f, vocalBodySungCharFraction(line, 2_000L), 0.001f)
        assertEquals(0.5f, vocalBodySungCharFraction(line, 3_000L), 0.001f)
        assertEquals(0.5f, vocalBodySungCharFraction(line, 3_999L), 0.001f)
        // Mid second word (5000ms -> 0.5 + 0.5*0.5 = 0.75)
        assertEquals(0.75f, vocalBodySungCharFraction(line, 5_000L), 0.001f)
        // End
        assertEquals(1f, vocalBodySungCharFraction(line, 6_000L), 0.001f)
    }

    @Test
    fun untimedInlinePronunciationStaysStaticWhenFauxOffAndFollowsWordWhenFauxOn() {
        val line = LyricLine(
            timeMs = 1_000L,
            endMs = 4_000L,
            text = "花火",
            parts = listOf(
                TimedTextPart(from = 0, until = 1, text = "花", startMs = 1_000L, endMs = 2_000L),
                TimedTextPart(from = 1, until = 2, text = "火", startMs = 2_000L, endMs = 4_000L)
            ),
            hasExplicitWordTiming = true,
            pronunciationTrack = SelectedCompanionTrack(text = "はなび")
        )
        val style = LyricRenderStyle(
            primarySizeSp = 20f,
            fontScale = 1f,
            showPronunciation = true,
            pronunciationAligned = true
        )
        val layout = LyricLayoutEngine.layoutVocal(line, maxWidthPx = 400f, style = style, measurer = fixedMeasurer)
        if (layout.pronunciationInlineAligned) {
            val sweepOff = LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = false)
            assertNotNull(sweepOff.pronunciation)
            assertTrue(
                "Untimed inline pronunciation must stay static with faux OFF",
                sweepOff.pronunciation!!.segments.isEmpty()
            )
            val sweepOn = LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = true)
            assertNotNull(sweepOn.pronunciation)
            assertTrue(sweepOn.pronunciation!!.segments.isNotEmpty())
        } else {
            assertNull(LyricLayoutEngine.buildSweepPlan(line, layout, fauxWordTimingEnabled = false).pronunciation)
        }
    }

    @Test
    fun readingSpansIncludesZeroDurationTimedSyllables() {
        val spans = readingSpansFromParts(
            "きょう",
            listOf(
                TimedTextPart(0, 2, "きょ", sourceStartMs = 18_000L, sourceEndMs = 18_000L, startMs = 18_000L, endMs = 18_000L),
                TimedTextPart(2, 3, "う", sourceStartMs = 22_000L, sourceEndMs = 23_000L, startMs = 22_000L, endMs = 23_000L)
            )
        )
        assertEquals(
            listOf(
                ReadingSpan(0, 2, 18_000L, 18_000L),
                ReadingSpan(2, 3, 22_000L, 23_000L)
            ),
            spans
        )
    }
}
