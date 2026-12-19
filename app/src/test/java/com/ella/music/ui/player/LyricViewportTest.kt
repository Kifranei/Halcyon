package com.ella.music.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricViewportTest {
    @Test fun alreadyVisibleVoicesDoNotMoveAndPartiallyHiddenVoiceGetsMinimumScroll() {
        assertEquals(0f, lyricViewportDelta(listOf(LyricVisibleBounds(10f,100f),LyricVisibleBounds(110f,190f)),0f,200f))
        assertEquals(30f, lyricViewportDelta(listOf(LyricVisibleBounds(60f,150f),LyricVisibleBounds(160f,230f)),0f,200f))
        assertNull(lyricViewportDelta(listOf(LyricVisibleBounds(10f,150f),LyricVisibleBounds(160f,300f)),0f,200f))
    }
}
