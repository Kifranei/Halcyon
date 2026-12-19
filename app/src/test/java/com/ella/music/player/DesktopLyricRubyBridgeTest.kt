package com.ella.music.player

import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricRubySegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLyricRubyBridgeTest {

    @Test
    fun untimedRubySegmentsRoundTripPreservesBaseTextAndRubyBindings() {
        val original = listOf(
            LyricRubySegment(baseText = "花火", ruby = listOf(LyricRubyPart("はなび"))),
            LyricRubySegment(baseText = "が", ruby = emptyList()),
            LyricRubySegment(baseText = "夜空", ruby = listOf(LyricRubyPart("よぞら")))
        )

        val bases = original.map { it.baseText }
        val rubies = original.map { it.rubyText }

        val rebuilt = buildDesktopLyricRubySegments(bases, rubies)
        assertEquals(3, rebuilt.size)
        assertEquals("花火", rebuilt[0].baseText)
        assertEquals("はなび", rebuilt[0].rubyText)
        assertEquals("が", rebuilt[1].baseText)
        assertTrue(rebuilt[1].ruby.isEmpty())
        assertEquals("夜空", rebuilt[2].baseText)
        assertEquals("よぞら", rebuilt[2].rubyText)
    }
}
