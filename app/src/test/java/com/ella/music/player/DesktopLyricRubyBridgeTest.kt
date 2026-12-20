package com.ella.music.player

import androidx.compose.ui.graphics.Color
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.TimedTextPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopLyricRubyBridgeTest {
    @Test
    fun customOutlineSurvivesChangesToTheCoverTextColor() {
        val custom = 0xff42b883.toInt()
        val auto = DesktopLyricSettings.AUTO_OUTLINE
        assertEquals(Color(custom), desktopLyricOutlineColor(-1, custom))
        assertEquals(Color(custom), desktopLyricOutlineColor(0xff000000.toInt(), custom))
        assertEquals(Color.Black.copy(alpha = 0.9f), desktopLyricOutlineColor(-1, auto))
        assertEquals(Color.White.copy(alpha = 0.9f), desktopLyricOutlineColor(0xff000000.toInt(), auto))
    }

    @Test
    fun untimedRubySegmentsRoundTripPreservesBaseTextAndRubyBindings() {
        val original = listOf(
            TimedTextPart(from = 0, until = 2, text = "花火", ruby = listOf(LyricRubyPart("はなび"))),
            TimedTextPart(from = 2, until = 3, text = "が", ruby = emptyList()),
            TimedTextPart(from = 3, until = 5, text = "夜空", ruby = listOf(LyricRubyPart("よぞら")))
        )

        val bases = original.map { it.text }
        val rubies = original.map { it.ruby.joinToString("") { r -> r.text } }

        val rebuilt = buildDesktopLyricRubySegments(bases, rubies)
        assertEquals(3, rebuilt.size)
        assertEquals("花火", rebuilt[0].text)
        assertEquals("はなび", rebuilt[0].ruby.joinToString("") { it.text })
        assertEquals("が", rebuilt[1].text)
        assertTrue(rebuilt[1].ruby.isEmpty())
        assertEquals("夜空", rebuilt[2].text)
        assertEquals("よぞら", rebuilt[2].ruby.joinToString("") { it.text })
    }
}
