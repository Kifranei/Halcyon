package com.ella.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaNotificationButtonsTest {
    @Test
    fun oldPresetsRetainTheirDisplayedOrder() {
        assertEquals(listOf("favorite", "playback_mode"), SettingsManager.normalizeMediaNotificationButtonIds(""))
        assertEquals(listOf("favorite", "playback_mode"), SettingsManager.normalizeMediaNotificationButtonIds("playback_mode,favorite"))
        assertEquals(listOf("desktop_lyric", "playback_mode"), SettingsManager.normalizeMediaNotificationButtonIds("playback_mode,desktop_lyric"))
        assertEquals(listOf("desktop_lyric", "favorite"), SettingsManager.normalizeMediaNotificationButtonIds("desktop_lyric,favorite"))
    }

    @Test
    fun selectingOtherSideSwapsAndPersistsBothPositions() {
        val swapped = SettingsManager.updateMediaNotificationButton("", 0, "playback_mode")
        assertEquals(listOf("playback_mode", "favorite"), SettingsManager.normalizeMediaNotificationButtonIds(swapped))
        val close = SettingsManager.updateMediaNotificationButton(swapped, 1, "close")
        assertEquals(listOf("playback_mode", "close"), SettingsManager.normalizeMediaNotificationButtonIds(close))
        val moved = SettingsManager.updateMediaNotificationButton(close, 1, "playback_mode")
        assertEquals(listOf("close", "playback_mode"), SettingsManager.normalizeMediaNotificationButtonIds(moved))
    }
}
