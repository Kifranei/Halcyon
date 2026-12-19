package com.ella.music.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class DesktopLyricSettings(private val dataStore: DataStore<Preferences>) {
    companion object {
        const val MIN_WIDTH_PERCENT = 30
        const val MAX_WIDTH_PERCENT = 100
        // Custom outlines are opaque ARGB. Zero keeps automatic contrast in backups too.
        const val AUTO_OUTLINE = 0

        /**
         * #815 ⑥-③: visual style of the floating desktop lyric. [STYLE_CLASSIC] is the shared
         * player-page karaoke row; the other three reproduce the poster wall's highlight
         * full-screen lyric scenes (凝彩 / 绘光 / 商籁) on the overlay window.
         */
        const val STYLE_CLASSIC = 0
        /** 凝彩 — poster-wall "color field" PV-style cut composition. */
        const val STYLE_COLOR_FIELD = 1
        /** 绘光 — poster-wall "glow" warm light-field scene. */
        const val STYLE_GLOW = 2
        /** 商籁 — poster-wall "sonnet" editorial print composition. */
        const val STYLE_SONNET = 3
        const val STYLE_MAX = STYLE_SONNET

        val KEY_DESKTOP_LYRIC_ENABLED = booleanPreferencesKey("desktop_lyric_enabled")
        val KEY_DESKTOP_LYRIC_WORD_LIFT = booleanPreferencesKey("desktop_lyric_word_lift")
        val KEY_DESKTOP_LYRIC_HIDE_WHEN_PAUSED = booleanPreferencesKey("desktop_lyric_hide_when_paused")
        val KEY_DESKTOP_LYRIC_HIDE_IN_LANDSCAPE = booleanPreferencesKey("desktop_lyric_hide_in_landscape")
        val KEY_DESKTOP_LYRIC_HIDE_ON_PLAYER_PAGE = booleanPreferencesKey("desktop_lyric_hide_on_player_page")
        val KEY_DESKTOP_LYRIC_HIDE_ON_LYRICS_PAGE = booleanPreferencesKey("desktop_lyric_hide_on_lyrics_page")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_MODE = booleanPreferencesKey("desktop_lyric_status_bar_mode")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_WHEN_PAUSED = booleanPreferencesKey("desktop_lyric_status_bar_hide_when_paused")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_IN_LANDSCAPE = booleanPreferencesKey("desktop_lyric_status_bar_hide_in_landscape")
        val KEY_DESKTOP_LYRIC_WIDTH = intPreferencesKey("desktop_lyric_width")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_TOP_OFFSET = intPreferencesKey("desktop_lyric_status_bar_top_offset")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_POSITION = intPreferencesKey("desktop_lyric_status_bar_position")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_WIDTH = intPreferencesKey("desktop_lyric_status_bar_width")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_X_OFFSET = intPreferencesKey("desktop_lyric_status_bar_x_offset")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_ALIGN = intPreferencesKey("desktop_lyric_status_bar_text_align")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_VERTICAL_ALIGN = intPreferencesKey("desktop_lyric_status_bar_vertical_align")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY = intPreferencesKey("desktop_lyric_status_bar_secondary")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY_OPACITY = intPreferencesKey("desktop_lyric_status_bar_secondary_opacity")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_MERGE_SECONDARY = booleanPreferencesKey("desktop_lyric_status_bar_merge_secondary")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_FONT_SCALE = intPreferencesKey("desktop_lyric_status_bar_font_scale")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_TRANSLATION_SCALE = intPreferencesKey("desktop_lyric_status_bar_translation_scale")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_OPACITY = intPreferencesKey("desktop_lyric_status_bar_opacity")
        val KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_COLOR = intPreferencesKey("desktop_lyric_status_bar_text_color")
        val KEY_DESKTOP_LYRIC_LOCKED = booleanPreferencesKey("desktop_lyric_locked")
        val KEY_DESKTOP_LYRIC_FONT_SCALE = intPreferencesKey("desktop_lyric_font_scale")
        val KEY_DESKTOP_LYRIC_TRANSLATION_SCALE = intPreferencesKey("desktop_lyric_translation_scale")
        val KEY_DESKTOP_LYRIC_OPACITY = intPreferencesKey("desktop_lyric_opacity")
        val KEY_DESKTOP_LYRIC_TEXT_COLOR = intPreferencesKey("desktop_lyric_text_color")
        val KEY_DESKTOP_LYRIC_GLOW_ENABLED = booleanPreferencesKey("desktop_lyric_glow_enabled")
        val KEY_DESKTOP_LYRIC_OUTLINE_ENABLED = booleanPreferencesKey("desktop_lyric_outline_enabled")
        val KEY_DESKTOP_LYRIC_OUTLINE_COLOR = intPreferencesKey("desktop_lyric_outline_color")
        val KEY_DESKTOP_LYRIC_BACKGROUND_MODE = intPreferencesKey("desktop_lyric_background_mode")
        val KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY = intPreferencesKey("desktop_lyric_background_opacity")
        val KEY_DESKTOP_LYRIC_SYNC_COVER_CONTENT_COLOR = booleanPreferencesKey("desktop_lyric_sync_cover_content_color")
        val KEY_DESKTOP_LYRIC_GLOW_RADIUS_TENTHS = intPreferencesKey("desktop_lyric_glow_radius_tenths")
        val KEY_DESKTOP_LYRIC_CURRENT_LINE_POSITION = intPreferencesKey("desktop_lyric_current_line_position")
        val KEY_DESKTOP_LYRIC_UNSUNG_OPACITY = intPreferencesKey("desktop_lyric_unsung_opacity_tenths")
        /** #815.4: synthesize per-word karaoke timings for line-timed lyrics in the overlay. */
        val KEY_DESKTOP_LYRIC_FAUX_WORD_TIMING = booleanPreferencesKey("desktop_lyric_faux_word_timing")
        /** #815 ⑥-③: visual style, see [STYLE_CLASSIC]..[STYLE_SONNET]. */
        val KEY_DESKTOP_LYRIC_STYLE = intPreferencesKey("desktop_lyric_style")
        val KEY_DESKTOP_LYRIC_X = intPreferencesKey("desktop_lyric_x")
        val KEY_DESKTOP_LYRIC_Y = intPreferencesKey("desktop_lyric_y")
    }

    val desktopLyricEnabled: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_ENABLED] ?: false }
    val desktopLyricWordLift: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_WORD_LIFT] ?: true }
    suspend fun setDesktopLyricWordLift(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_WORD_LIFT] = enabled }
    }
    val desktopLyricHideWhenPaused: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_HIDE_WHEN_PAUSED] ?: true }
    val desktopLyricHideInLandscape: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_HIDE_IN_LANDSCAPE] ?: false }
    val desktopLyricHideOnPlayerPage: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_HIDE_ON_PLAYER_PAGE] ?: false }
    val desktopLyricHideOnLyricsPage: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_HIDE_ON_LYRICS_PAGE] ?: false }
    val desktopLyricStatusBarMode: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_STATUS_BAR_MODE] ?: false }
    val desktopLyricStatusBarHideWhenPaused: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_WHEN_PAUSED] ?: true }
    val desktopLyricStatusBarHideInLandscape: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_IN_LANDSCAPE] ?: false }
    val desktopLyricWidth: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_WIDTH] ?: 72).coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
    }
    val desktopLyricStatusBarTopOffset: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_TOP_OFFSET] ?: 16).coerceIn(0, 120) }
    val desktopLyricStatusBarPosition: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_POSITION] ?: SettingsManager.DESKTOP_LYRIC_STATUS_POSITION_CENTER).coerceIn(0, 2) }
    val desktopLyricStatusBarWidth: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_STATUS_BAR_WIDTH] ?: 72).coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
    }
    val desktopLyricStatusBarXOffset: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_X_OFFSET] ?: 0).coerceIn(-640, 640) }
    val desktopLyricStatusBarTextAlign: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_ALIGN] ?: SettingsManager.DESKTOP_LYRIC_STATUS_ALIGN_LEFT).coerceIn(0, 2) }
    val desktopLyricStatusBarVerticalAlign: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_VERTICAL_ALIGN] ?: SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_TOP).coerceIn(0, 2) }
    val desktopLyricStatusBarSecondary: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY] ?: SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_OFF).coerceIn(0, 2) }
    val desktopLyricStatusBarSecondaryOpacity: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY_OPACITY] ?: 67).coerceIn(20, 100) }
    val desktopLyricStatusBarMergeSecondary: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_STATUS_BAR_MERGE_SECONDARY] ?: false }
    val desktopLyricStatusBarFontScale: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_FONT_SCALE] ?: 100).coerceIn(80, 220) }
    val desktopLyricStatusBarTranslationScale: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_TRANSLATION_SCALE] ?: 90).coerceIn(80, 220) }
    val desktopLyricStatusBarOpacity: Flow<Int> = dataStore.data.map { (it[KEY_DESKTOP_LYRIC_STATUS_BAR_OPACITY] ?: 100).coerceIn(35, 100) }
    val desktopLyricStatusBarTextColor: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_COLOR] ?: -1 }
    val desktopLyricLocked: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_LOCKED] ?: false }
    val desktopLyricFontScale: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_FONT_SCALE] ?: 100 }
    val desktopLyricTranslationScale: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_TRANSLATION_SCALE] ?: 90 }
    val desktopLyricOpacity: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_OPACITY] ?: 100 }
    val desktopLyricTextColor: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_TEXT_COLOR] ?: -1 }
    val desktopLyricGlowEnabled: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_GLOW_ENABLED] ?: false }
    val desktopLyricOutlineEnabled: Flow<Boolean> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_OUTLINE_ENABLED] ?: false }
    val desktopLyricOutlineColor: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_OUTLINE_COLOR] ?: AUTO_OUTLINE }
    val desktopLyricBackgroundMode: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_BACKGROUND_MODE] ?: 0).coerceIn(0, 2)
    }
    val desktopLyricBackgroundOpacity: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY] ?: 58).coerceIn(20, 90)
    }
    val desktopLyricSyncCoverContentColor: Flow<Boolean> = dataStore.data.map {
        it[KEY_DESKTOP_LYRIC_SYNC_COVER_CONTENT_COLOR] ?: false
    }
    /** Glow blur radius in tenths of a percent of the default (1000 = 100.0%). */
    val desktopLyricGlowRadiusTenths: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_GLOW_RADIUS_TENTHS] ?: 1000).coerceIn(0, 2000)
    }
    val desktopLyricCurrentLinePosition: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_CURRENT_LINE_POSITION]
            ?: SettingsManager.DESKTOP_LYRIC_LINE_POSITION_CENTER)
            .coerceIn(0, SettingsManager.DESKTOP_LYRIC_LINE_POSITION_MAIN)
    }
    /**
     * Unsung-word karaoke opacity in tenths of a percent (1000 = 100.0%), or -1 to follow the
     * shared `lyric_unsung_opacity` setting (#727).
     */
    val desktopLyricUnsungOpacityTenths: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_UNSUNG_OPACITY] ?: -1).coerceIn(-1, 1000)
    }
    /** #815.4 「逐行歌词逐字化」 for the floating desktop lyric; mirrors the player-page option. */
    val desktopLyricFauxWordTiming: Flow<Boolean> = dataStore.data.map {
        it[KEY_DESKTOP_LYRIC_FAUX_WORD_TIMING] ?: false
    }
    /** #815 ⑥-③: selected desktop lyric style, clamped to the known range. */
    val desktopLyricStyle: Flow<Int> = dataStore.data.map {
        (it[KEY_DESKTOP_LYRIC_STYLE] ?: STYLE_CLASSIC).coerceIn(STYLE_CLASSIC, STYLE_MAX)
    }
    val desktopLyricX: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_X] ?: Int.MIN_VALUE }
    val desktopLyricY: Flow<Int> = dataStore.data.map { it[KEY_DESKTOP_LYRIC_Y] ?: Int.MIN_VALUE }

    suspend fun setDesktopLyricEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_ENABLED] = enabled }
    }

    suspend fun setDesktopLyricHideWhenPaused(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_HIDE_WHEN_PAUSED] = enabled }
    }

    suspend fun setDesktopLyricHideInLandscape(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_HIDE_IN_LANDSCAPE] = enabled }
    }

    suspend fun setDesktopLyricHideOnPlayerPage(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_HIDE_ON_PLAYER_PAGE] = enabled }
    }

    suspend fun setDesktopLyricHideOnLyricsPage(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_HIDE_ON_LYRICS_PAGE] = enabled }
    }

    suspend fun setDesktopLyricStatusBarMode(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_MODE] = enabled }
    }

    suspend fun setDesktopLyricStatusBarHideWhenPaused(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_WHEN_PAUSED] = enabled }
    }

    suspend fun setDesktopLyricStatusBarHideInLandscape(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_IN_LANDSCAPE] = enabled }
    }

    suspend fun setDesktopLyricWidth(widthPercent: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_WIDTH] = widthPercent.coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
        }
    }

    suspend fun setDesktopLyricStatusBarTopOffset(offsetDp: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_TOP_OFFSET] = offsetDp.coerceIn(0, 120) }
    }

    suspend fun setDesktopLyricStatusBarPosition(position: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_POSITION] = position.coerceIn(0, 2) }
    }

    suspend fun setDesktopLyricStatusBarWidth(widthPercent: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_STATUS_BAR_WIDTH] = widthPercent.coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT)
        }
    }

    suspend fun setDesktopLyricStatusBarXOffset(offsetDp: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_X_OFFSET] = offsetDp.coerceIn(-640, 640) }
    }

    suspend fun setDesktopLyricStatusBarTextAlign(align: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_ALIGN] = align.coerceIn(0, 2) }
    }

    suspend fun setDesktopLyricStatusBarVerticalAlign(align: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_VERTICAL_ALIGN] = align.coerceIn(0, 2) }
    }

    suspend fun setDesktopLyricStatusBarSecondary(mode: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY] = mode.coerceIn(0, 2) }
    }

    suspend fun setDesktopLyricStatusBarSecondaryOpacity(opacity: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY_OPACITY] = opacity.coerceIn(20, 100) }
    }

    suspend fun setDesktopLyricStatusBarMergeSecondary(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_MERGE_SECONDARY] = enabled }
    }

    suspend fun setDesktopLyricStatusBarFontScale(scale: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_FONT_SCALE] = scale.coerceIn(80, 220) }
    }

    suspend fun setDesktopLyricStatusBarTranslationScale(scale: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_TRANSLATION_SCALE] = scale.coerceIn(80, 220) }
    }

    suspend fun setDesktopLyricStatusBarOpacity(opacity: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STATUS_BAR_OPACITY] = opacity.coerceIn(35, 100) }
    }

    suspend fun setDesktopLyricStatusBarTextColor(color: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_COLOR] = color
            it[KEY_DESKTOP_LYRIC_TEXT_COLOR] = color
        }
    }

    suspend fun setDesktopLyricLocked(locked: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_LOCKED] = locked }
    }

    suspend fun setDesktopLyricFontScale(scale: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_FONT_SCALE] = scale.coerceIn(80, 220) }
    }

    suspend fun setDesktopLyricTranslationScale(scale: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_TRANSLATION_SCALE] = scale.coerceIn(80, 220) }
    }

    suspend fun setDesktopLyricOpacity(opacity: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_OPACITY] = opacity.coerceIn(35, 100) }
    }

    suspend fun setDesktopLyricTextColor(color: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_TEXT_COLOR] = color
            it[KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_COLOR] = color
        }
    }

    suspend fun setDesktopLyricGlowEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_GLOW_ENABLED] = enabled }
    }

    suspend fun setDesktopLyricOutlineEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_OUTLINE_ENABLED] = enabled }
    }

    suspend fun setDesktopLyricOutlineColor(color: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_OUTLINE_COLOR] = color }
    }

    suspend fun setDesktopLyricBackgroundMode(mode: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_BACKGROUND_MODE] = mode.coerceIn(0, 2) }
    }

    suspend fun setDesktopLyricBackgroundOpacity(opacity: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY] = opacity.coerceIn(20, 90) }
    }

    suspend fun setDesktopLyricSyncCoverContentColor(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_SYNC_COVER_CONTENT_COLOR] = enabled }
    }

    suspend fun setDesktopLyricGlowRadiusTenths(tenths: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_GLOW_RADIUS_TENTHS] = tenths.coerceIn(0, 2000) }
    }

    suspend fun setDesktopLyricCurrentLinePosition(position: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_CURRENT_LINE_POSITION] =
                position.coerceIn(0, SettingsManager.DESKTOP_LYRIC_LINE_POSITION_MAIN)
        }
    }

    /** Pass -1 to make the floating lyric follow the shared unsung-opacity setting again. */
    suspend fun setDesktopLyricUnsungOpacityTenths(tenths: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_UNSUNG_OPACITY] = tenths.coerceIn(-1, 1000) }
    }

    suspend fun setDesktopLyricFauxWordTiming(enabled: Boolean) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_FAUX_WORD_TIMING] = enabled }
    }

    suspend fun setDesktopLyricStyle(style: Int) {
        dataStore.edit { it[KEY_DESKTOP_LYRIC_STYLE] = style.coerceIn(STYLE_CLASSIC, STYLE_MAX) }
    }

    suspend fun setDesktopLyricPosition(x: Int, y: Int) {
        dataStore.edit {
            it[KEY_DESKTOP_LYRIC_X] = x
            it[KEY_DESKTOP_LYRIC_Y] = y
        }
    }

    suspend fun resetDesktopLyricPosition() {
        dataStore.edit {
            it.remove(KEY_DESKTOP_LYRIC_X)
            it.remove(KEY_DESKTOP_LYRIC_Y)
        }
    }
}
