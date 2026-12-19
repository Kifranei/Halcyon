package com.ella.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAudioToolSettingsTest {
    private val defaults = listOf("builtin", "alpha", "beta")

    @Test
    fun blankLegacyValueKeepsEveryToolEnabled() {
        val config = ExternalAudioToolConfig.parse("", defaults, ExternalAudioToolLaunchMode.CurrentTask)

        assertEquals(defaults, config.visibleIds(defaults))
        assertEquals(ExternalAudioToolLaunchMode.CurrentTask, config.launchMode)
    }

    @Test
    fun legacyFixedToolMigratesToOnlyThatToolEnabled() {
        val config = ExternalAudioToolConfig.parse("alpha", defaults, ExternalAudioToolLaunchMode.CurrentTask)

        assertEquals(listOf("alpha"), config.visibleIds(defaults))
        assertEquals(setOf("builtin", "beta"), config.hidden)
    }

    @Test
    fun legacyAskEachTimeKeepsEveryToolEnabled() {
        val config = ExternalAudioToolConfig.parse("ask_each_time", defaults, ExternalAudioToolLaunchMode.NewTask)

        assertEquals(defaults, config.visibleIds(defaults))
        assertEquals(ExternalAudioToolLaunchMode.NewTask, config.launchMode)
    }

    @Test
    fun serializedConfigRoundTripsOrderVisibilityAndLaunchMode() {
        val original = ExternalAudioToolConfig(
            order = listOf("beta", "builtin", "alpha"),
            hidden = setOf("alpha"),
            launchMode = ExternalAudioToolLaunchMode.NewTaskExcludeRecents
        )

        val restored = ExternalAudioToolConfig.parse(
            original.serialize(),
            defaults,
            ExternalAudioToolLaunchMode.CurrentTask
        )

        assertEquals(listOf("beta", "builtin"), restored.visibleIds(defaults))
        assertEquals(ExternalAudioToolLaunchMode.NewTaskExcludeRecents, restored.launchMode)
    }

    @Test
    fun normalizingDropsUnknownToolsAndAppendsNewTools() {
        val config = ExternalAudioToolConfig(
            order = listOf("unknown", "beta"),
            hidden = setOf("beta", "unknown"),
            launchMode = ExternalAudioToolLaunchMode.NewTask
        ).normalized(defaults)

        assertEquals(listOf("beta", "builtin", "alpha"), config.order)
        assertEquals(setOf("beta"), config.hidden)
    }

    @Test
    fun customAppsRoundTripThroughJson() {
        val apps = listOf(
            ExternalAudioToolCustomApp("custom_a", "Tool A", "com.example.a", ".MainActivity"),
            ExternalAudioToolCustomApp("custom_b", "Tool B", "com.example.b", "com.example.b.EditActivity")
        )

        assertEquals(apps, decodeExternalAudioToolCustomApps(encodeExternalAudioToolCustomApps(apps)))
    }

    @Test
    fun invalidCustomAppEntriesAreIgnored() {
        val decoded = decodeExternalAudioToolCustomApps(
            """[{"label":"","package":"com.example","class":"A"},{"label":"Tool","package":"com.example","class":"A"}]"""
        )

        assertEquals(1, decoded.size)
        assertTrue(decoded.single().id.startsWith("custom_"))
    }
}
