package com.ella.music.player

import androidx.compose.ui.graphics.Color
import com.ella.music.data.DesktopLyricSettings
import org.junit.Assert.assertEquals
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
}
