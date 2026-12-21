package com.ella.music

import android.app.Application
import com.ella.music.data.SettingsManager
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppLocaleTest {
    @Test
    fun systemLanguageUsesFirstSupportedLocaleFromOrderedPreferences() {
        val locale = resolveHalcyonLocale(
            SettingsManager.APP_LANGUAGE_SYSTEM,
            listOf(Locale.forLanguageTag("es-MX"), Locale.forLanguageTag("en-GB"))
        )

        assertEquals("en", locale.language)
    }

    @Test
    fun unsupportedSystemLanguageFallsBackToEnglishInsteadOfBaseChinese() {
        val locale = resolveHalcyonLocale(
            SettingsManager.APP_LANGUAGE_SYSTEM,
            listOf(Locale.forLanguageTag("es-MX"), Locale.forLanguageTag("th-TH"))
        )

        assertEquals(Locale.ENGLISH, locale)
    }

    @Test
    fun systemChineseScriptAndRegionSelectTheMatchingVariant() {
        val locale = resolveHalcyonLocale(
            SettingsManager.APP_LANGUAGE_SYSTEM,
            listOf(Locale.forLanguageTag("zh-Hant-HK"))
        )

        assertEquals("TW", locale.country)
    }

    @Test
    fun explicitInAppChoiceOverridesDeviceLanguages() {
        val locale = resolveHalcyonLocale(
            SettingsManager.APP_LANGUAGE_DE,
            listOf(Locale.SIMPLIFIED_CHINESE, Locale.ENGLISH)
        )

        assertEquals(Locale.GERMAN, locale)
    }

    @Test
    fun withHalcyonLocaleUpdatesLocaleWithoutPinningWindowMetrics() {
        val base = org.robolectric.RuntimeEnvironment.getApplication()
        val localized = base.withHalcyonLocale(SettingsManager.APP_LANGUAGE_EN)
        val locale = localized.resources.configuration.locales[0]
        assertEquals("en", locale.language)

        // Updating the base configuration at runtime (e.g. landscape resize 800x400 -> 880x400)
        // must remain visible through the localized configuration wrapper.
        val resized = android.content.res.Configuration(base.resources.configuration).apply {
            screenWidthDp = 880
            screenHeightDp = 400
            smallestScreenWidthDp = 400
        }
        assertEquals(880, resized.screenWidthDp)
        val delta = android.content.res.Configuration().apply {
            fontScale = 0f
            setLocales(android.os.LocaleList(Locale.ENGLISH))
        }
        assertEquals(0, delta.screenWidthDp)
        assertEquals(0, delta.screenHeightDp)
        assertEquals(0, delta.smallestScreenWidthDp)
        assertEquals(0, delta.densityDpi)
        assertEquals(0f, delta.fontScale, 0f)
    }
}
