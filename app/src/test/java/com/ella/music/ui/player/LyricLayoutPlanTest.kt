package com.ella.music.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricLayoutPlanTest {
    @Test fun prefersBalancedRowsAndPreservesLatinSyllablesAndPunctuation() {
        assertEquals(listOf(0..3, 4..6), balancedLyricRows(IntArray(7){1}, BooleanArray(7){true}, 6, "春风吹过山谷里".map { it.toString() }))
        val texts = listOf("今", "夜", "sing", "ing", "吧")
        assertEquals(listOf(0..1, 2..4), balancedLyricRows(intArrayOf(1,1,2,2,1), lyricUnitBreakAllowedBefore(texts),5,texts))
        assertFalse(lyricUnitBreakAllowedBefore(listOf("风","，"))[1])
        assertEquals(listOf(0..0,1..2), balancedLyricRows(intArrayOf(1,1,1),booleanArrayOf(true,true,true),10,listOf("a\n","b","c")))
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
        val spans = readingSpans("na na un", listOf(com.ella.music.data.model.LyricWord("na",100,200),
            com.ella.music.data.model.LyricWord("na",300,400),com.ella.music.data.model.LyricWord("un",0,0)))
        assertEquals(listOf(ReadingSpan(0,2,100,200),ReadingSpan(3,5,300,400)),spans)
    }
}
