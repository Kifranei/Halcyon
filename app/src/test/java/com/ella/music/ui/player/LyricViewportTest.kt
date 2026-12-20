package com.ella.music.ui.player

import org.junit.Assert.*
import org.junit.Test

class LyricViewportTest {
    @Test fun interludesUseSeparateItemCoordinatesEvenAtTheEndOfALongSong() {
        val interludes=listOf(AppleMusicInterlude(4_000,12_000,2),AppleMusicInterlude(200_000,240_000,51))
        val target=lyricScrollTarget(51,interludes.last(),interludes,52)
        assertEquals(51,target.lineIndex)
        assertEquals(52,target.itemIndex)
        val singing=lyricScrollTarget(51,null,interludes,52)
        assertEquals(51,singing.lineIndex)
        assertEquals(53,singing.itemIndex)
    }
    @Test fun alreadyVisibleVoicesDoNotMoveAndPartiallyHiddenVoiceGetsMinimumScroll() {
        assertEquals(0f, lyricViewportDelta(listOf(LyricVisibleBounds(10f,100f),LyricVisibleBounds(110f,190f)),0f,200f))
        assertEquals(30f, lyricViewportDelta(listOf(LyricVisibleBounds(60f,150f),LyricVisibleBounds(160f,230f)),0f,200f))
        assertNull(lyricViewportDelta(listOf(LyricVisibleBounds(10f,150f),LyricVisibleBounds(160f,300f)),0f,200f))
    }
}
