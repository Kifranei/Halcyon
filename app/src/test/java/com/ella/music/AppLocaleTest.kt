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
        var capturedOverride: android.content.res.Configuration? = null
        val spyContext = object : android.content.ContextWrapper(base) {
            override fun createConfigurationContext(overrideConfiguration: android.content.res.Configuration): android.content.Context {
                capturedOverride = android.content.res.Configuration(overrideConfiguration)
                return super.createConfigurationContext(overrideConfiguration)
            }
        }

        val localized = spyContext.withHalcyonLocale(SettingsManager.APP_LANGUAGE_EN)
        assertEquals("en", localized.resources.configuration.locales[0].language)

        val override = requireNotNull(capturedOverride)
        assertEquals("en", override.locales[0].language)
        assertEquals(android.content.res.Configuration.SCREEN_WIDTH_DP_UNDEFINED, override.screenWidthDp)
        assertEquals(android.content.res.Configuration.SCREEN_HEIGHT_DP_UNDEFINED, override.screenHeightDp)
        assertEquals(android.content.res.Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED, override.smallestScreenWidthDp)
        assertEquals(android.content.res.Configuration.DENSITY_DPI_UNDEFINED, override.densityDpi)
        assertEquals(0f, override.fontScale, 0f)
    }
}
