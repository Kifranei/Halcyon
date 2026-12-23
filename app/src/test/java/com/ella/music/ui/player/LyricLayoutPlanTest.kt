package com.ella.music.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricLayoutPlanTest {
    @Test fun staticUnitsPreserveShapingGraphemesAndHardBreaks() {
        val text = "生命👨‍👩‍👧‍👦\nsing together مرحبا"
        val units = staticLyricLayoutUnits(text)
        assertEquals(text, units.joinToString(""))
        assertEquals(listOf("生", "命", "👨‍👩‍👧‍👦\n", "sing ", "together ", "مرحبا"), units)
        val rows = balancedLyricRows(IntArray(units.size) { 1 }, lyricUnitBreakAllowedBefore(units), 100, units)
        assertEquals(listOf(0..2, 3..5), rows)
    }
    @Test fun prefersBalancedRowsAndPreservesLatinSyllablesAndPunctuation() {
        assertEquals(listOf(0..3, 4..6), balancedLyricRows(IntArray(7){1}, BooleanArray(7){true}, 6, "春风吹过山谷里".map { it.toString() }))
        val texts = listOf("今", "夜", "sing", "ing", "吧")
        assertEquals(listOf(0..1, 2..4), balancedLyricRows(intArrayOf(1,1,2,2,1), lyricUnitBreakAllowedBefore(texts),5,texts))
        assertFalse(lyricUnitBreakAllowedBefore(listOf("风","，"))[1])
        assertEquals(listOf(0..0,1..2), balancedLyricRows(intArrayOf(1,1,1),booleanArrayOf(true,true,true),10,listOf("a\n","b","c")))
    }
    @Test fun phraseFragmentsUseMeasuredDistanceAndKeepSourceSeekTimeAndGraphemes() {
        val customMeasurer = object : LyricTextMeasurer {
            override fun measureRun(text: String, style: MeasuredTextStyle): MeasuredRun {
                val width = when {
                    text.trim() == "iii" -> 10f
                    text.trim() == "WWW" -> 30f
                    else -> text.length * 10f
                }
                return MeasuredRun(width, style.lineHeightSp, style.fontSizeSp, isRtl = false)
            }
        }
        val phraseLine = com.ella.music.data.model.LyricLine(
            timeMs = 1_000L,
            endMs = 5_000L,
            text = "iii WWW",
            parts = listOf(
                com.ella.music.data.model.TimedTextPart(0, 7, "iii WWW", 1_000L, 5_000L, 1_000L, 5_000L)
            )
        )
        val phrasePrepared = prepareVocalForRender(phraseLine, VocalRenderConfig())
        val phrasePlan = LyricLayoutEngine.layoutVocal(
            prepared = phrasePrepared,
            maxWidthPx = 35f,
            style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f),
            measurer = customMeasurer
        )
        assertEquals(2, phrasePlan.blocks.size)
        assertTrue(phrasePlan.blocks.all { it.seekStartMs == 1_000L })

        val family = "生命👨‍👩‍👧‍👦"
        val familyLine = com.ella.music.data.model.LyricLine(
            timeMs = 0L,
            endMs = 4_000L,
            text = family,
            parts = listOf(
                com.ella.music.data.model.TimedTextPart(0, family.length, family, 0L, 4_000L, 0L, 4_000L)
            )
        )
        val familyPlan = LyricLayoutEngine.layoutVocal(
            prepared = prepareVocalForRender(familyLine, VocalRenderConfig()),
            maxWidthPx = 10f,
            style = LyricRenderStyle(primarySizeSp = 10f, fontScale = 1f),
            measurer = customMeasurer
        )
        assertEquals(3, familyPlan.blocks.size)
        assertEquals(family, familyPlan.blocks.joinToString("") { it.text })
    }
    @Test fun candidateBudgetHandlesLongLinesAndReportsCost() {
        val began = System.nanoTime()
        repeat(100) { assertTrue(balancedLyricRows(IntArray(120){10},BooleanArray(120){true},320).isNotEmpty()) }
        println("120 candidates, 100 layouts: ${(System.nanoTime()-began)/1_000_000.0} ms")
        val rows = balancedLyricRows(IntArray(1000){10},BooleanArray(1000){true},320)
        assertEquals(1000, rows.sumOf { it.count() })
        assertTrue(rows.all { it.count() <= 32 })
    }
    @Test fun sweepUsesVisualDistanceAndRespectsDirectionAndGaps() {
        val rtl = SweepSegment(androidx.compose.ui.geometry.Rect(0f,0f,20f,10f),true,100.0,300.0)
        assertEquals(0f,rtl.fraction(50),0f)
        assertEquals(.5f,rtl.fraction(200),0f)
        assertEquals(1f,rtl.fraction(400),0f)
        val spans = readingSpans(
            "na na un",
            listOf(
                PreparedPronSegment(0, 2, "na", SegmentTiming.Timed(100, 200)),
                PreparedPronSegment(3, 5, "na", SegmentTiming.Timed(300, 400)),
                PreparedPronSegment(6, 8, "un", SegmentTiming.Static)
            )
        )
        assertEquals(listOf(ReadingSpan(0,2,100,200),ReadingSpan(3,5,300,400)),spans)
    }
}
