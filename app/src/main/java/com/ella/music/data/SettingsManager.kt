package com.ella.music.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import androidx.annotation.StringRes
import com.ella.music.R
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.Locale

internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "ella_settings")

internal fun isRestorableDynamicStringPreferenceKey(keyName: String): Boolean =
    keyName.startsWith("pinned_")

private fun String.parseRecentPlaybackMap(): Map<String, String> =
    split(',')
        .mapNotNull { item ->
            val separator = item.indexOf('=')
            if (separator <= 0) null
            else item.substring(0, separator).trim().takeIf(String::isNotBlank)?.let { key ->
                key to item.substring(separator + 1).trim()
            }
        }
        .toMap()

data class MusicFreePluginConfig(val id: String, val url: String, val name: String, val script: String)

data class LxSourceConfig(
    val id: String,
    val url: String,
    val name: String,
    val script: String
)

enum class BottomBarGlassEffect {
    Blur,
    LiquidGlass
}

/**
 * Selects the bottom navigation presentation.  The glass effect preference is
 * kept separately for backwards compatibility with older backups.
 */
enum class BottomBarStyle {
    Normal,
    Floating,
    LiquidGlass,
    FloatingPill
}

class SettingsManager(private val context: Context) :
    SystemLyricSettingsAccess by SystemLyricSettingsAccessImpl(context),
    PlaybackSettingsAccess by PlaybackSettingsAccessImpl(context),
    AudioEffectSettingsAccess by AudioEffectSettingsAccessImpl(context),
    EqualizerPresetSettingsAccess by EqualizerPresetSettingsAccessImpl(context),
    LyricSettingsAccess by LyricSettingsAccessImpl(context),
    PlayerUiSettingsAccess by PlayerUiSettingsAccessImpl(context),
    AppearanceSettingsAccess by AppearanceSettingsAccessImpl(context),
    LibrarySettingsAccess by LibrarySettingsAccessImpl(context),
    SortSettingsAccess by SortSettingsAccessImpl(context),
    RemoteSourceSettingsAccess by RemoteSourceSettingsAccessImpl(context) {

    internal val applicationContext: Context get() = context.applicationContext

    val musicFreePlugins: Flow<List<MusicFreePluginConfig>> = context.dataStore.data.map { it.musicFreePlugins() }
    val selectedMusicFreePluginId: Flow<String> = context.dataStore.data.map { it[KEY_MUSICFREE_SELECTED_PLUGIN_ID].orEmpty() }
    suspend fun setMusicFreePlugin(url: String, name: String, script: String) {
        context.dataStore.edit {
            val plugin = MusicFreePluginConfig(
                id = url.toMusicFreePluginId(script),
                url = url.trim(),
                name = name.ifBlank { "MusicFree 插件" },
                script = script
            )
            val plugins = it.musicFreePlugins().filterNot { existing -> existing.id == plugin.id } + plugin
            it[KEY_MUSICFREE_PLUGINS_JSON] = plugins.toMusicFreeJson()
            it[KEY_MUSICFREE_SELECTED_PLUGIN_ID] = plugin.id
        }
    }

    suspend fun setMusicFreePlugins(importedPlugins: List<MusicFreePluginConfig>) {
        if (importedPlugins.isEmpty()) return
        context.dataStore.edit { prefs ->
            val existing = prefs.musicFreePlugins()
            val merged = (existing + importedPlugins)
                .asReversed()
                .distinctBy { it.id }
                .asReversed()
            prefs[KEY_MUSICFREE_PLUGINS_JSON] = merged.toMusicFreeJson()
            prefs[KEY_MUSICFREE_SELECTED_PLUGIN_ID] = importedPlugins.first().id
        }
    }

    suspend fun selectMusicFreePlugin(id: String) {
        context.dataStore.edit { prefs ->
            val plugin = prefs.musicFreePlugins().firstOrNull { it.id == id } ?: return@edit
            prefs[KEY_MUSICFREE_SELECTED_PLUGIN_ID] = plugin.id
        }
    }

    suspend fun removeMusicFreePlugin(id: String) {
        context.dataStore.edit { prefs ->
            val plugins = prefs.musicFreePlugins().filterNot { it.id == id }
            if (plugins.isEmpty()) {
                prefs.remove(KEY_MUSICFREE_PLUGINS_JSON)
                prefs.remove(KEY_MUSICFREE_SELECTED_PLUGIN_ID)
            } else {
                val selected = plugins.firstOrNull { it.id == prefs[KEY_MUSICFREE_SELECTED_PLUGIN_ID] } ?: plugins.first()
                prefs[KEY_MUSICFREE_PLUGINS_JSON] = plugins.toMusicFreeJson()
                prefs[KEY_MUSICFREE_SELECTED_PLUGIN_ID] = selected.id
            }
        }
    }

    private fun Preferences.musicFreePlugins(): List<MusicFreePluginConfig> {
        val json = this[KEY_MUSICFREE_PLUGINS_JSON].orEmpty()
        if (json.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            List(array.length()) { index ->
                val item = array.getJSONObject(index)
                MusicFreePluginConfig(
                    id = item.optString("id"),
                    url = item.optString("url"),
                    name = item.optString("name").ifBlank { "MusicFree 插件" },
                    script = item.optString("script")
                )
            }.filter { it.id.isNotBlank() && it.script.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun List<MusicFreePluginConfig>.toMusicFreeJson(): String {
        val array = JSONArray()
        forEach { plugin ->
            array.put(
                JSONObject()
                    .put("id", plugin.id)
                    .put("url", plugin.url)
                    .put("name", plugin.name)
                    .put("script", plugin.script)
            )
        }
        return array.toString()
    }

    private fun String.toMusicFreePluginId(script: String): String {
        val source = trim().ifBlank { script.take(64) }
        return "musicfree_${source.hashCode()}"
    }

    suspend fun resetToDefaults() {
        context.dataStore.edit { preferences -> preferences.clear() }
    }

    fun recentPlaybackLimit(tab: String): Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[KEY_RECENT_PLAYBACK_LIMITS].orEmpty()
            .parseRecentPlaybackMap()[tab]
            ?.toIntOrNull()
            ?.coerceAtLeast(RECENT_PLAYBACK_UNLIMITED)
            ?: DEFAULT_RECENT_PLAYBACK_LIMIT
    }

    fun recentPlaybackShowDate(tab: String): Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_RECENT_PLAYBACK_SHOW_DATES].orEmpty()
            .parseRecentPlaybackMap()[tab]
            ?.toBooleanStrictOrNull()
            ?: DEFAULT_RECENT_PLAYBACK_SHOW_DATE
    }

    val recentPlaybackCollectionTypes: Flow<Set<String>> = context.dataStore.data.map { preferences ->
        preferences[KEY_RECENT_PLAYBACK_COLLECTION_TYPES]
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_RECENT_PLAYBACK_COLLECTION_TYPES.split(',').toSet()
    }

    val recentPlaybackFolderTypes: Flow<Set<String>> = context.dataStore.data.map {
        parseRecentPlaybackTypes(it[KEY_RECENT_PLAYBACK_FOLDER_TYPES], setOf("folder", "nested_folder"))
    }
    val recentPlaybackMvTypes: Flow<Set<String>> = context.dataStore.data.map {
        parseRecentPlaybackTypes(it[KEY_RECENT_PLAYBACK_MV_TYPES], setOf("local", "online"))
    }

    suspend fun setRecentPlaybackFolderTypes(types: Set<String>) {
        context.dataStore.edit { it[KEY_RECENT_PLAYBACK_FOLDER_TYPES] = types.sorted().joinToString(",") }
    }
    suspend fun setRecentPlaybackMvTypes(types: Set<String>) {
        context.dataStore.edit { it[KEY_RECENT_PLAYBACK_MV_TYPES] = types.sorted().joinToString(",") }
    }

    suspend fun setRecentPlaybackLimit(tab: String, limit: Int) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RECENT_PLAYBACK_LIMITS] = preferences[KEY_RECENT_PLAYBACK_LIMITS]
                .orEmpty()
                .parseRecentPlaybackMap()
                .plus(tab to limit.coerceAtLeast(RECENT_PLAYBACK_UNLIMITED).toString())
                .entries
                .joinToString(",") { (key, value) -> "$key=$value" }
        }
    }

    private fun analyticsCardField(field: String, default: String): Flow<String> =
        context.dataStore.data.map { preferences ->
            preferences[KEY_ANALYTICS_CARD_CONFIG].orEmpty()
                .parseRecentPlaybackMap()[field] ?: default
        }

    private suspend fun setAnalyticsCardField(field: String, value: String) {
        context.dataStore.edit { preferences ->
            preferences[KEY_ANALYTICS_CARD_CONFIG] = preferences[KEY_ANALYTICS_CARD_CONFIG]
                .orEmpty()
                .parseRecentPlaybackMap()
                .plus(field to value)
                .entries
                .joinToString(",") { (key, v) -> "$key=$v" }
        }
    }

    /** Rows shown on the "听歌历史" memories card (3–30). */
    val analyticsHistoryCardCount: Flow<Int> =
        analyticsCardField("history_count", "20").map { it.toIntOrNull()?.coerceIn(3, 30) ?: 20 }

    suspend fun setAnalyticsHistoryCardCount(count: Int) =
        setAnalyticsCardField("history_count", count.coerceIn(3, 30).toString())

    /** Time range feeding a ranking card ("duration" or "count"): 7d/1m/3m/6m/1y/all. */
    fun analyticsRankingRange(kind: String): Flow<String> =
        analyticsCardField("${kind}_range", "all")

    suspend fun setAnalyticsRankingRange(kind: String, range: String) =
        setAnalyticsCardField("${kind}_range", range)

    /** Rows shown on a ranking card ("duration" or "count"), 3–30. */
    fun analyticsRankingCount(kind: String): Flow<Int> =
        analyticsCardField("${kind}_count", "10").map { it.toIntOrNull()?.coerceIn(3, 30) ?: 10 }

    suspend fun setAnalyticsRankingCount(kind: String, count: Int) =
        setAnalyticsCardField("${kind}_count", count.coerceIn(3, 30).toString())

    /**
     * Shared ordering for history-style surfaces (#781): [ANALYTICS_HISTORY_SORT_DEFAULT]
     * keeps each surface's own default (listening-calendar day detail earliest-first, the
     * memories 听歌历史 card latest-first); [ANALYTICS_HISTORY_SORT_ASC] and
     * [ANALYTICS_HISTORY_SORT_DESC] force the same direction on both once the user toggles.
     */
    val analyticsHistorySortMode: Flow<Int> =
        analyticsCardField("history_sort_mode", ANALYTICS_HISTORY_SORT_DEFAULT.toString())
            .map { it.toIntOrNull()?.coerceIn(ANALYTICS_HISTORY_SORT_DEFAULT, ANALYTICS_HISTORY_SORT_DESC) ?: ANALYTICS_HISTORY_SORT_DEFAULT }

    suspend fun setAnalyticsHistorySortMode(mode: Int) =
        setAnalyticsCardField("history_sort_mode", mode.coerceIn(ANALYTICS_HISTORY_SORT_DEFAULT, ANALYTICS_HISTORY_SORT_DESC).toString())

    suspend fun setRecentPlaybackShowDate(tab: String, show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RECENT_PLAYBACK_SHOW_DATES] = preferences[KEY_RECENT_PLAYBACK_SHOW_DATES]
                .orEmpty()
                .parseRecentPlaybackMap()
                .plus(tab to show.toString())
                .entries
                .joinToString(",") { (key, value) -> "$key=$value" }
        }
    }

    suspend fun setRecentPlaybackCollectionTypes(types: Set<String>) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RECENT_PLAYBACK_COLLECTION_TYPES] = types
                .filter(String::isNotBlank)
                .distinct()
                .joinToString(",")
        }
    }

    val randomSortSeed: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[KEY_RANDOM_SORT_SEED] ?: DEFAULT_RANDOM_SORT_SEED
    }

    suspend fun setRandomSortSeed(seed: Int) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RANDOM_SORT_SEED] = seed
        }
    }

    // #836: 开启后「随机 · 升序」按当前播放队列顺序排列页面歌曲，「随机 · 降序」为其逆序。
    val randomSortFollowsPlayback: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_RANDOM_SORT_FOLLOWS_PLAYBACK] ?: false
    }

    suspend fun setRandomSortFollowsPlayback(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_RANDOM_SORT_FOLLOWS_PLAYBACK] = enabled
        }
    }

    companion object {
        @Volatile
        private var instance: SettingsManager? = null

        fun getInstance(context: Context): SettingsManager =
            instance ?: synchronized(this) {
                instance ?: SettingsManager(context.applicationContext).also { instance = it }
            }

        /** History ordering (#781): keep each surface's own default until the user toggles. */
        const val ANALYTICS_HISTORY_SORT_DEFAULT = 0
        const val ANALYTICS_HISTORY_SORT_ASC = 1
        const val ANALYTICS_HISTORY_SORT_DESC = 2

        val KEY_LYRICON_ENABLED = booleanPreferencesKey("lyricon_enabled")
        val KEY_LYRICON_TRANSLATION = booleanPreferencesKey("lyricon_translation")
        val KEY_LYRICON_PRONUNCIATION = booleanPreferencesKey("lyricon_pronunciation")
        val KEY_AUTO_SCAN = booleanPreferencesKey("auto_scan")
        /** Cold-start incremental scan for local and remote libraries; default on. */
        val KEY_COLD_START_AUTO_SCAN = booleanPreferencesKey("cold_start_auto_scan")
        const val DEFAULT_COLD_START_AUTO_SCAN = true
        val KEY_AUTO_SCAN_LOCAL_PLAYLISTS = booleanPreferencesKey("auto_scan_local_playlists")
        val KEY_GAPLESS = booleanPreferencesKey("gapless_playback")
        val KEY_KARAOKE_ACCOMPANIMENT = booleanPreferencesKey("karaoke_accompaniment")
        val KEY_SETUP_WIZARD_COMPLETED = booleanPreferencesKey("setup_wizard_completed")
        val KEY_CROSSFADE_ENABLED = booleanPreferencesKey("crossfade_enabled")
        val KEY_CROSSFADE_KEEP_OUTRO = booleanPreferencesKey("crossfade_keep_outro")
        val KEY_CROSSFADE_DURATION_MS = intPreferencesKey("crossfade_duration_ms")
        val KEY_CROSSFADE_CURVE = intPreferencesKey("crossfade_curve")
        val KEY_PLAY_COUNT_THRESHOLD_PERCENT = intPreferencesKey("play_count_threshold_percent")
        val KEY_PLAY_COUNT_THRESHOLD_DURATION_MS = intPreferencesKey("play_count_threshold_duration_ms")
        val KEY_THEME_MODE = intPreferencesKey("theme_mode")
        val KEY_MONET_COLOR_MODE = intPreferencesKey("monet_color_mode")
        val KEY_CUSTOM_ACCENT_COLOR = stringPreferencesKey("custom_accent_color")
        val KEY_PLAYER_BACKGROUND_THEME = intPreferencesKey("player_background_theme")
        val KEY_APP_FONT_SCALE_PERCENT = intPreferencesKey("app_font_scale_percent")
        val KEY_APP_DISPLAY_SCALE_PERCENT = intPreferencesKey("app_display_scale_percent")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_APP_ICON_STYLE = stringPreferencesKey("app_icon_style")
        val KEY_RECENTS_ICON_FOLLOWS_SYSTEM_THEME = booleanPreferencesKey("recents_icon_follows_system_theme")
        val KEY_WIDGET_SAFE_LAYOUT = booleanPreferencesKey("widget_safe_layout")
        val KEY_LIBRARY_SOURCE = stringPreferencesKey("library_source")
        val KEY_BOTTOM_BAR_STYLE = stringPreferencesKey("bottom_bar_style")
        val KEY_BOTTOM_BAR_GLASS_EFFECT = stringPreferencesKey("bottom_bar_glass_effect")
        val KEY_BOTTOM_BAR_CORNER_RADIUS = intPreferencesKey("bottom_bar_corner_radius")
        val KEY_BOTTOM_BAR_LIQUID_BLUR_RADIUS = intPreferencesKey("bottom_bar_liquid_blur_radius")
        val KEY_BOTTOM_BAR_LIQUID_REFRACTION_HEIGHT =
            intPreferencesKey("bottom_bar_liquid_refraction_height")
        val KEY_BOTTOM_BAR_LIQUID_REFRACTION_AMOUNT =
            intPreferencesKey("bottom_bar_liquid_refraction_amount")
        val KEY_BOTTOM_BAR_LIQUID_CHROMATIC_ABERRATION =
            intPreferencesKey("bottom_bar_liquid_chromatic_aberration")
        val KEY_BOTTOM_DOCK_ITEMS = stringPreferencesKey("bottom_dock_items")
        val KEY_BOTTOM_DOCK_STARTUP_ITEM = stringPreferencesKey("bottom_dock_startup_item")
        val KEY_HOME_SEARCH_TARGET = stringPreferencesKey("home_search_target")
        val KEY_BOTTOM_DOCK_MERGE_SEARCH = booleanPreferencesKey("bottom_dock_merge_search")
        val KEY_TICKER_ENABLED = booleanPreferencesKey("ticker_enabled")
        val KEY_TICKER_HIDE_NOTIFICATION = booleanPreferencesKey("ticker_hide_notification")
        val KEY_TICKER_HEADS_UP_LYRICS = booleanPreferencesKey("ticker_heads_up_lyrics")
        val KEY_MEDIA_NOTIFICATION_BUTTONS = stringPreferencesKey("media_notification_buttons")
        val KEY_LIVE_UPDATE_LYRIC_ENABLED = booleanPreferencesKey("live_update_lyric_enabled")
        val KEY_LIVE_UPDATE_LYRIC_MODE = intPreferencesKey("live_update_lyric_mode")
        val KEY_LIVE_UPDATE_LYRIC_DISPLAY_MODE = intPreferencesKey("live_update_lyric_display_mode")
        val KEY_LIVE_UPDATE_LYRIC_SECONDARY_MODE = intPreferencesKey("live_update_lyric_secondary_mode")
        val KEY_XIAOMI_SUPER_ISLAND_LYRIC_ENABLED = booleanPreferencesKey("xiaomi_super_island_lyric_enabled")
        val KEY_XIAOMI_SUPER_ISLAND_SETTINGS = stringPreferencesKey("xiaomi_super_island_settings")
        val KEY_VIVO_ATOM_WALKMAN_WHITELIST_ENABLED = booleanPreferencesKey("vivo_atom_walkman_whitelist_enabled")
        val KEY_VIVO_MEDIA_ISLAND_ENABLED = booleanPreferencesKey("vivo_media_island_enabled")
        val KEY_VIVO_MEDIA_ISLAND_ONLY = booleanPreferencesKey("vivo_media_island_only")
        val KEY_SAMSUNG_FLOATING_LYRIC_TRANSLATION = booleanPreferencesKey("samsung_floating_lyric_translation")
        val KEY_STATUS_BAR_ALLOW_PHONETIC = booleanPreferencesKey("status_bar_allow_phonetic")
        val KEY_DESKTOP_LYRIC_ENABLED = booleanPreferencesKey("desktop_lyric_enabled")
        val KEY_DESKTOP_LYRIC_WORD_LIFT = booleanPreferencesKey("desktop_lyric_word_lift")
        val KEY_SMB_URL = stringPreferencesKey("smb_url")
        val KEY_SMB_USERNAME = stringPreferencesKey("smb_username")
        val KEY_SMB_DOMAIN = stringPreferencesKey("smb_domain")
        val KEY_SMB_PROTOCOL = stringPreferencesKey("smb_protocol")
        val KEY_FTP_CONFIG = stringPreferencesKey("ftp_config")
        val KEY_SFTP_CONFIG = stringPreferencesKey("sftp_config")
        val KEY_ARTIST_IMAGE_SAVE_LOCATION = stringPreferencesKey("artist_image_save_location")
        val KEY_MV_DOWNLOAD_LOCATION = stringPreferencesKey("mv_download_location")
        val KEY_MV_DOWNLOAD_TEMPLATE = stringPreferencesKey("mv_download_template")
        val KEY_SONG_DOWNLOAD_LOCATION = stringPreferencesKey("song_download_location")
        val KEY_POSTER_WALL_SOURCE = stringPreferencesKey("poster_wall_source")
        val KEY_POSTER_WALL_STACK_LAYOUTS = stringPreferencesKey("poster_wall_stack_layouts")
        val KEY_POSTER_WALL_STACKED = booleanPreferencesKey("poster_wall_stacked")
        val KEY_SPOTIFY_CANVAS_ENABLED = booleanPreferencesKey("spotify_canvas_enabled")
        val KEY_SPOTIFY_CANVAS_AUTO_HIDE = booleanPreferencesKey("spotify_canvas_auto_hide_controls")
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
        val KEY_DESKTOP_LYRIC_BACKGROUND_MODE = intPreferencesKey("desktop_lyric_background_mode")
        val KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY = intPreferencesKey("desktop_lyric_background_opacity")
        val KEY_DESKTOP_LYRIC_SYNC_COVER_CONTENT_COLOR = booleanPreferencesKey("desktop_lyric_sync_cover_content_color")
        val KEY_DESKTOP_LYRIC_GLOW_RADIUS_TENTHS = intPreferencesKey("desktop_lyric_glow_radius_tenths")
        val KEY_DESKTOP_LYRIC_CURRENT_LINE_POSITION = intPreferencesKey("desktop_lyric_current_line_position")
        val KEY_DESKTOP_LYRIC_UNSUNG_OPACITY = intPreferencesKey("desktop_lyric_unsung_opacity_tenths")
        /** #815.4: synthesize per-word karaoke timings for line-timed lyrics in the overlay. */
        val KEY_DESKTOP_LYRIC_FAUX_WORD_TIMING = booleanPreferencesKey("desktop_lyric_faux_word_timing")
        val KEY_DESKTOP_LYRIC_X = intPreferencesKey("desktop_lyric_x")
        val KEY_DESKTOP_LYRIC_Y = intPreferencesKey("desktop_lyric_y")
        val KEY_SUPER_LYRIC_ENABLED = booleanPreferencesKey("super_lyric_enabled")
        val KEY_SUPER_LYRIC_TRANSLATION = booleanPreferencesKey("super_lyric_translation")
        val KEY_SUPER_LYRIC_PRONUNCIATION = booleanPreferencesKey("super_lyric_pronunciation")
        val KEY_LYRIC_GETTER_ENABLED = booleanPreferencesKey("lyric_getter_enabled")
        val KEY_MIN_DURATION = intPreferencesKey("min_duration_sec")
        val KEY_FILTER_VIDEO_FILES = booleanPreferencesKey("filter_video_files")
        /** When album tags are blank, use the parent folder name as the album (#655). */
        val KEY_FOLDER_NAME_AS_ALBUM_WHEN_MISSING = booleanPreferencesKey("folder_name_as_album_when_missing")
        val KEY_REPLAYGAIN_ENABLED = booleanPreferencesKey("replaygain_enabled")
        val KEY_REPLAYGAIN_MODE = intPreferencesKey("replaygain_mode")
        val KEY_REPLAYGAIN_PREAMP_HUNDREDTHS_DB = intPreferencesKey("replaygain_preamp_hundredths_db")
        val KEY_RESUME_PLAYBACK_POSITION = booleanPreferencesKey("resume_playback_position")
        val KEY_AUDIO_FOCUS_DISABLED = booleanPreferencesKey("audio_focus_disabled")
        val KEY_SHUFFLE_MODE = intPreferencesKey("shuffle_mode")
        val KEY_RANDOM_SORT_SEED = intPreferencesKey("random_sort_seed")
        val KEY_SHUFFLE_RESHUFFLE_ON_STARTUP = booleanPreferencesKey("shuffle_reshuffle_on_startup")
        val KEY_RANDOM_SORT_FOLLOWS_PLAYBACK = booleanPreferencesKey("random_sort_follows_playback")
        val KEY_DISABLE_SEQUENTIAL_PLAYBACK = booleanPreferencesKey("disable_sequential_playback")
        val KEY_PLAYBACK_MODE_STOP_AFTER_CURRENT = booleanPreferencesKey("playback_mode_stop_after_current")
        val KEY_PREVIOUS_BUTTON_ACTION = intPreferencesKey("previous_button_action")
        val KEY_PAUSED_SWITCH_MODE = intPreferencesKey("paused_switch_mode")
        val KEY_LYRIC_SOURCE_MODE = intPreferencesKey("lyric_source_mode")
        val KEY_LYRIC_SOURCE_PRIORITY = stringPreferencesKey("lyric_source_priority")
        val KEY_LYRICO_PLUGIN_ENABLED_IDS = stringPreferencesKey("lyrico_plugin_enabled_ids")
        val KEY_LYRIC_MATCH_SAVE_DESTINATION = intPreferencesKey("lyric_match_save_destination")
        val KEY_IGNORE_LYRIC_HEADER_TAGS = booleanPreferencesKey("ignore_lyric_header_tags")
        val KEY_HIDE_LYRIC_EXTRA_INFO = booleanPreferencesKey("hide_lyric_extra_info")
        val KEY_LYRIC_LINE_BLACKLIST = stringPreferencesKey("lyric_line_blacklist")
        val KEY_LYRIC_OFFSET_OVERRIDES = stringPreferencesKey("lyric_offset_overrides")
        val KEY_PLAYER_LYRIC_TEXT_ALIGN = intPreferencesKey("player_lyric_text_align")
        val KEY_LYRIC_PRONUNCIATION_BELOW = booleanPreferencesKey("lyric_pronunciation_below")
        val KEY_LYRIC_PAGE_TRANSLATION = booleanPreferencesKey("lyric_page_translation")
        val KEY_LYRIC_PAGE_KEEP_SCREEN_ON = booleanPreferencesKey("lyric_page_keep_screen_on")
        val KEY_APPLE_MUSIC_LYRICS_WORD_LIFT = booleanPreferencesKey("apple_music_lyrics_word_lift")
        val KEY_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS = intPreferencesKey("apple_music_lyrics_sustain_threshold_ms")
        val KEY_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE = intPreferencesKey("apple_music_lyrics_sustain_tail_mode")
        val KEY_LYRIC_RAINBOW_ENABLED = booleanPreferencesKey("lyric_rainbow_enabled")
        val KEY_LYRIC_SUSTAIN_MOTION = booleanPreferencesKey("lyric_sustain_motion")
        val KEY_LYRIC_LINE_END_HOLD_MS = intPreferencesKey("lyric_line_end_hold_ms")
        const val DEFAULT_LYRIC_LINE_END_HOLD_MS = 800
        const val LYRIC_LINE_END_HOLD_MIN_MS = 0
        const val LYRIC_LINE_END_HOLD_MAX_MS = 3_000
        const val LYRIC_LINE_END_HOLD_STEP_MS = 100
        const val LYRIC_LINE_END_HOLD_INFINITE_MS = -1
        fun normalizeLyricLineEndHoldMs(value: Int): Int = when {
            value < 0 -> LYRIC_LINE_END_HOLD_INFINITE_MS
            else -> value.coerceIn(LYRIC_LINE_END_HOLD_MIN_MS, LYRIC_LINE_END_HOLD_MAX_MS)
        }
        val KEY_LYRIC_HDR_HIGHLIGHT_ENABLED = booleanPreferencesKey("lyric_hdr_highlight_enabled")
        /** HDR highlight brightness in tenths of SDR white (15 = 1.5×, 25 = 2.5×). */
        val KEY_LYRIC_HDR_BRIGHTNESS = intPreferencesKey("lyric_hdr_brightness_tenths")
        const val LYRIC_HDR_BRIGHTNESS_MIN = 15
        const val LYRIC_HDR_BRIGHTNESS_MAX = 25
        const val DEFAULT_LYRIC_HDR_BRIGHTNESS = 20
        val KEY_LYRIC_OPENING_TEMPLATE = stringPreferencesKey("lyric_opening_template")
        val KEY_LYRIC_OPENING_AS_FALLBACK = booleanPreferencesKey("lyric_opening_as_fallback")
        val KEY_LYRIC_SHARE_LONG_PRESS_ENABLED = booleanPreferencesKey("lyric_share_long_press_enabled")
        const val DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS = 1_200
        const val MIN_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS = 300
        const val MAX_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS = 3_000
        const val STEP_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS = 1
        /** Held-note tail after endTimeMs: extended keeps the soft release, immediate cuts off. */
        const val APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_EXTENDED = 0
        const val APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_IMMEDIATE = 1
        const val DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE = APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_EXTENDED
        val KEY_MINI_PLAYER_LYRIC_TRANSLATION = booleanPreferencesKey("mini_player_lyric_translation")
        val KEY_MINI_PLAYER_LYRIC_SECONDARY = intPreferencesKey("mini_player_lyric_secondary")
        val KEY_MINI_PLAYER_COVER_ROTATION = booleanPreferencesKey("mini_player_cover_rotation")
        val KEY_MINI_PLAYER_LYRICS_ENABLED = booleanPreferencesKey("mini_player_lyrics_enabled")
        val KEY_MINI_PLAYER_RIGHT_BUTTON = intPreferencesKey("mini_player_right_button")
        val KEY_MINI_PLAYER_SWIPE_TO_OPEN_PLAYER = booleanPreferencesKey("mini_player_swipe_to_open_player")
        val KEY_MINI_PLAYER_LONG_PRESS_SOURCE = booleanPreferencesKey("mini_player_long_press_source")
        val KEY_PLAYER_PROGRESS_INFO_INDEX = intPreferencesKey("player_progress_info_index")
        val KEY_PLAYER_PROGRESS_SHOW_QUALITY = booleanPreferencesKey("player_progress_show_quality")
        val KEY_PLAYER_PROGRESS_SHOW_AUDIO_INFO = booleanPreferencesKey("player_progress_show_audio_info")
        val KEY_PLAYER_PROGRESS_SHOW_OUTPUT_DEVICE = booleanPreferencesKey("player_progress_show_output_device")
        val KEY_PLAYER_PROGRESS_INFO_PRIORITY = stringPreferencesKey("player_progress_info_priority")
        val KEY_PLAYER_PROGRESS_LONG_PRESS_CYCLE = booleanPreferencesKey("player_progress_long_press_cycle")
        val KEY_PLAYER_PROGRESS_INFO_SEPARATED = booleanPreferencesKey("player_progress_info_separated")
        val KEY_TRANSPORT_BUTTON_OUTLINES = booleanPreferencesKey("transport_button_outlines")
        val KEY_PLAYER_QUALITY_CHIP_OUTLINE = booleanPreferencesKey("player_quality_chip_outline")
        val KEY_PLAYER_TAP_SEEK_ENABLED = booleanPreferencesKey("player_tap_seek_enabled")
        val KEY_PLAYER_SHOW_TOTAL_DURATION = booleanPreferencesKey("player_show_total_duration")
        val KEY_SLEEP_TIMER_SHOW_QUEUE = booleanPreferencesKey("sleep_timer_show_queue")
        val KEY_PLAYER_SHOW_SONG_ANNOTATION = booleanPreferencesKey("player_show_song_annotation")
        val KEY_PLAYER_COVER_SWIPE_ENABLED = booleanPreferencesKey("player_cover_swipe_enabled")
        val KEY_PLAYER_COVER_LONG_PRESS_PREVIEW_ENABLED = booleanPreferencesKey("player_cover_long_press_preview_enabled")
        val KEY_LYRIC_NON_CURRENT_BLUR_PERCENT = intPreferencesKey("lyric_non_current_blur_percent")
        val KEY_LYRIC_INACTIVE_OPACITY = intPreferencesKey("lyric_inactive_opacity")
        val KEY_LYRIC_UNSUNG_OPACITY = intPreferencesKey("lyric_unsung_opacity")
        // #781: player-side lyric display overrides (player_lyric_*). They are independent of
        // the shared lyric_* family and of the desktop_lyric_* overlay settings.
        /** Current-line focus anchor in ten-thousandths of the lyric viewport height. */
        val KEY_PLAYER_LYRIC_FOCUS_POSITION = intPreferencesKey("player_lyric_focus_position")
        /** Which point of the current lyric row-block sits on the focus anchor. */
        val KEY_PLAYER_LYRIC_BLOCK_ALIGN = intPreferencesKey("player_lyric_block_align")
        /** Whole-line opacity (tenths of a percent) for a current line without word timing. */
        val KEY_PLAYER_LYRIC_UNSUNG_OPACITY = intPreferencesKey("player_lyric_unsung_opacity")
        /** Non-current line base opacity in tenths of a percent. */
        val KEY_PLAYER_LYRIC_DIMMED_OPACITY = intPreferencesKey("player_lyric_dimmed_opacity")
        /** Render line-timed lyrics with synthesized per-word karaoke timings. */
        val KEY_PLAYER_LYRIC_FAUX_WORD_TIMING = booleanPreferencesKey("player_lyric_faux_word_timing")
        val KEY_LYRIC_WORD_SEEK_ENABLED = booleanPreferencesKey("lyric_word_seek_enabled")
        val KEY_LYRIC_TOUCH_FEEDBACK_ENABLED = booleanPreferencesKey("lyric_touch_feedback_enabled")
        val KEY_PLAYER_MINI_LYRIC_SCALE = intPreferencesKey("player_mini_lyric_scale")
        val KEY_PLAYER_MINI_LYRIC_PRIMARY_SIZE = intPreferencesKey("player_mini_lyric_primary_size")
        val KEY_PLAYER_MINI_LYRIC_SECONDARY_SIZE = intPreferencesKey("player_mini_lyric_secondary_size")
        val KEY_PLAYER_MINI_LYRIC_LINE_SPACING = intPreferencesKey("player_mini_lyric_line_spacing")
        val KEY_PLAYER_MINI_LYRIC_TEXT_ALIGN = intPreferencesKey("player_mini_lyric_text_align")
        val KEY_LYRIC_PAUSE_CURRENT_ONLY = booleanPreferencesKey("lyric_pause_current_only")
        val KEY_PLAYER_IMMERSIVE_LYRIC_SWIPE = booleanPreferencesKey("player_immersive_lyric_swipe")
        val KEY_PLAYER_TITLE_POSITION = intPreferencesKey("player_title_position")
        val KEY_PLAYER_PAGE_STYLE = intPreferencesKey("player_page_style")
        val KEY_PLAYER_LYRICS_CORNER_ACTIONS = booleanPreferencesKey("player_lyrics_corner_actions")
        val KEY_PLAYER_ACTION_MENU_LAYOUT = stringPreferencesKey("player_action_menu_layout")
        val KEY_PLAYER_SHORTCUT_ITEMS = stringPreferencesKey("player_shortcut_items")
        const val DEFAULT_PLAYER_SHORTCUT_ITEMS = "speed,equalizer,timer,add_to_playlist,play_next"
        const val MAX_PLAYER_SHORTCUT_ITEMS = 5
        val KEY_NON_IMMERSIVE_PLAYER_SHORTCUT_ITEMS = stringPreferencesKey("non_immersive_player_shortcut_items")
        const val DEFAULT_NON_IMMERSIVE_PLAYER_SHORTCUT_ITEMS = "info,share,timer,edit_tags"
        const val MAX_NON_IMMERSIVE_PLAYER_SHORTCUT_ITEMS = 4

        val KEY_SORT_MENU_STYLE = intPreferencesKey("sort_menu_style")
        const val SORT_MENU_STYLE_DROPDOWN = 0
        const val SORT_MENU_STYLE_BOTTOM_SHEET = 1
        val KEY_LIST_ACTION_MENU_LAYOUT = stringPreferencesKey("list_action_menu_layout")
        val KEY_SONG_INFO_LAYOUT = stringPreferencesKey("song_info_layout")
        val KEY_QUEUE_TOOLBAR_LAYOUT = stringPreferencesKey("queue_toolbar_layout")
        val KEY_PLAYER_LANDSCAPE_STYLE = intPreferencesKey("player_landscape_style")
        val KEY_PLAYER_CLOCK_COLOR = intPreferencesKey("player_clock_color")
        val KEY_PLAYER_KEEP_SCREEN_ON = booleanPreferencesKey("player_keep_screen_on")
        val KEY_QUEUE_REMEMBER_SCROLL = booleanPreferencesKey("queue_remember_scroll")
        val KEY_PLAYER_LANDSCAPE_HIDE_SYSTEM_BARS = booleanPreferencesKey("player_landscape_hide_system_bars")
        val KEY_PLAYER_HDR_GLOW = booleanPreferencesKey("player_hdr_glow")
        val KEY_PLAYER_IMMERSIVE_COVER = booleanPreferencesKey("player_immersive_cover")
        val KEY_APPLE_MUSIC_PLAYER_IMMERSIVE_COVER = booleanPreferencesKey("apple_music_player_immersive_cover")
        val KEY_PLAYER_CENTER_TITLE = booleanPreferencesKey("player_center_title")
        val KEY_PLAYER_SHOW_FAVORITE_BUTTON = booleanPreferencesKey("player_show_favorite_button")
        val KEY_PLAYER_TITLE_MARQUEE = booleanPreferencesKey("player_title_marquee")
        val KEY_PLAYER_SUBTITLE_MARQUEE = booleanPreferencesKey("player_subtitle_marquee")
        val KEY_PLAYER_TITLE_OPENS_ALBUM = booleanPreferencesKey("player_title_opens_album")
        val KEY_APPLE_MUSIC_USE_APPLE_FAVORITE = booleanPreferencesKey("apple_music_use_apple_favorite")
        val KEY_PLAYER_FAVORITE_HEART_PINK = booleanPreferencesKey("player_favorite_heart_pink")
        val KEY_PLAYER_COVER_CONTENT_COLOR = booleanPreferencesKey("player_cover_content_color")
        val KEY_PLAYER_ALBUM_COVER_CORNER_RADIUS = intPreferencesKey("player_album_cover_corner_radius")
        val KEY_PLAYER_MUSIC_VIDEO_CORNER_RADIUS = intPreferencesKey("player_music_video_corner_radius")
        val KEY_SYSTEM_BARS_MODE = intPreferencesKey("system_bars_mode")
        val KEY_PLAYER_SYSTEM_BARS_MODE = intPreferencesKey("player_system_bars_mode")
        val KEY_SYSTEM_BARS_RESERVE_SPACE =
            booleanPreferencesKey("system_bars_reserve_space")
        // Kept so older backups and installations can migrate the former all-or-nothing switch.
        val KEY_HIDE_SYSTEM_BARS = booleanPreferencesKey("hide_system_bars")
        val KEY_PLAYER_DYNAMIC_FLOW_ENABLED = booleanPreferencesKey("player_dynamic_flow_enabled")
        val KEY_PLAYER_APPLE_FLOW_SPEED = intPreferencesKey("player_apple_flow_speed")
        val KEY_AUDIO_VISUALIZER_RAINBOW = booleanPreferencesKey("audio_visualizer_rainbow")
        val KEY_AUDIO_VISUALIZER_ENABLED = booleanPreferencesKey("audio_visualizer_enabled")
        val KEY_AUDIO_VISUALIZER_BLUR = intPreferencesKey("audio_visualizer_blur")
        val KEY_HOME_FEATURE_STYLE = intPreferencesKey("home_feature_style")
        val KEY_AUDIO_VISUALIZER_OPACITY = intPreferencesKey("audio_visualizer_opacity")
        val KEY_AUDIO_VISUALIZER_STYLE = intPreferencesKey("audio_visualizer_style")
        val KEY_AUDIO_VISUALIZER_HEIGHT = intPreferencesKey("audio_visualizer_height")
        val KEY_PLAYER_PROGRESS_STYLE = intPreferencesKey("player_progress_style")
        val KEY_PLAYER_WAVEFORM_SCALE_ANIMATION = booleanPreferencesKey("player_waveform_scale_animation")
        val KEY_PLAYER_WAVEFORM_DENSITY = intPreferencesKey("player_waveform_density")
        val KEY_PLAYER_WAVEFORM_PEAK_HEIGHT = intPreferencesKey("player_waveform_peak_height")
        val KEY_EQ_ENABLED = booleanPreferencesKey("audio_eq_enabled")
        val KEY_EQ_PRESET = intPreferencesKey("audio_eq_preset")
        val KEY_EQ_BANDS = stringPreferencesKey("audio_eq_bands")
        val KEY_MASTER_GAIN_ENABLED = booleanPreferencesKey("audio_master_gain_enabled")
        val KEY_MASTER_GAIN_TENTHS_DB = intPreferencesKey("audio_master_gain_tenths_db")
        val KEY_BASS_BOOST_ENABLED = booleanPreferencesKey("audio_bass_boost_enabled")
        val KEY_BASS_BOOST_STRENGTH = intPreferencesKey("audio_bass_boost_strength")
        val KEY_VIRTUALIZER_ENABLED = booleanPreferencesKey("audio_virtualizer_enabled")
        val KEY_VIRTUALIZER_STRENGTH = intPreferencesKey("audio_virtualizer_strength")
        val KEY_REVERB_PRESET = intPreferencesKey("audio_reverb_preset")
        val KEY_EQ_Q = intPreferencesKey("audio_eq_q")
        val KEY_TONE_BASS_DB = intPreferencesKey("audio_tone_bass_db")
        val KEY_TONE_TREBLE_DB = intPreferencesKey("audio_tone_treble_db")
        val KEY_COMP_ENABLED = booleanPreferencesKey("audio_comp_enabled")
        val KEY_COMP_THRESHOLD_DB = intPreferencesKey("audio_comp_threshold_db")
        val KEY_COMP_RATIO = intPreferencesKey("audio_comp_ratio")
        val KEY_COMP_MAKEUP_DB = intPreferencesKey("audio_comp_makeup_db")
        val KEY_STEREO_WIDTH = intPreferencesKey("audio_stereo_width")
        val KEY_SURROUND_360_ENABLED = booleanPreferencesKey("audio_surround_360_enabled")
        val KEY_SURROUND_360_INTENSITY = intPreferencesKey("audio_surround_360_intensity")
        val KEY_SURROUND_360_ROTATION_SPEED = intPreferencesKey("audio_surround_360_rotation_speed")
        val KEY_PANORAMIC_360_ENABLED = booleanPreferencesKey("audio_panoramic_360_enabled")
        val KEY_PANORAMIC_360_INTENSITY = intPreferencesKey("audio_panoramic_360_intensity")
        val KEY_PANORAMIC_360_AZIMUTH_DEGREES = intPreferencesKey("audio_panoramic_360_azimuth_degrees")
        val KEY_PANORAMIC_360_ELEVATION_DEGREES = intPreferencesKey("audio_panoramic_360_elevation_degrees")
        val KEY_LOUDNESS_BALANCE_ENABLED = booleanPreferencesKey("audio_loudness_balance_enabled")
        val KEY_LOUDNESS_PERCENT = intPreferencesKey("audio_loudness_percent")
        val KEY_CHANNEL_BALANCE = intPreferencesKey("audio_channel_balance")
        val KEY_CROSSFEED_ENABLED = booleanPreferencesKey("audio_crossfeed_enabled")
        val KEY_CROSSFEED_LOW_CUT_HZ = intPreferencesKey("audio_crossfeed_low_cut_hz")
        val KEY_CROSSFEED_HIGH_CUT_HZ = intPreferencesKey("audio_crossfeed_high_cut_hz")
        val KEY_CROSSFEED_ATTENUATION_TENTHS_DB = intPreferencesKey("audio_crossfeed_attenuation_tenths_db")
        val KEY_MONO_BASS_ENABLED = booleanPreferencesKey("audio_mono_bass_enabled")
        val KEY_MONO_BASS_CROSSOVER_HZ = intPreferencesKey("audio_mono_bass_crossover_hz")
        val KEY_MONO_BASS_AMOUNT = intPreferencesKey("audio_mono_bass_amount")
        val KEY_SPEAKER_OUTPUT_ENABLED = booleanPreferencesKey("audio_speaker_output_enabled")
        val KEY_SPEAKER_OUTPUT_MODE = intPreferencesKey("audio_speaker_output_mode")
        val KEY_SPEAKER_OUTPUT_STRENGTH = intPreferencesKey("audio_speaker_output_strength")
        val KEY_DYNAMIC_EQ_ENABLED = booleanPreferencesKey("audio_dynamic_eq_enabled")
        val KEY_DYNAMIC_EQ_INTENSITY = intPreferencesKey("audio_dynamic_eq_intensity")
        val KEY_DE_ESSER_AMOUNT = intPreferencesKey("audio_de_esser_amount")
        val KEY_DE_ESSER_FREQUENCY_HZ = intPreferencesKey("audio_de_esser_frequency_hz")
        val KEY_MOOG_LADDER_ENABLED = booleanPreferencesKey("audio_moog_ladder_enabled")
        val KEY_MOOG_LADDER_MODE = intPreferencesKey("audio_moog_ladder_mode")
        val KEY_MOOG_LADDER_CUTOFF_HZ = intPreferencesKey("audio_moog_ladder_cutoff_hz")
        val KEY_MOOG_LADDER_RESONANCE = intPreferencesKey("audio_moog_ladder_resonance")
        val KEY_MOOG_LADDER_DRIVE_DB = intPreferencesKey("audio_moog_ladder_drive_db")
        val KEY_MOOG_LADDER_MIX = intPreferencesKey("audio_moog_ladder_mix")
        val KEY_PEAK_LIMITER_ENABLED = booleanPreferencesKey("audio_peak_limiter_enabled")
        val KEY_PLATFORM_SPATIAL_AUDIO_ENABLED = booleanPreferencesKey("audio_platform_spatial_audio_enabled")
        val KEY_PEQ_ENABLED = booleanPreferencesKey("audio_eq_peq_enabled")
        val KEY_PEQ_BANDS = stringPreferencesKey("audio_eq_peq_bands")
        val KEY_PEQ_PREAMP_TENTHS_DB = intPreferencesKey("audio_eq_peq_preamp_tenths_db")
        val KEY_USB_DAC_MODE = booleanPreferencesKey("usb_dac_mode")
        val KEY_DYNAMIC_COVER_ENABLED = booleanPreferencesKey("dynamic_cover_enabled")
        val KEY_MUSIC_VIDEO_SYNC_ENABLED = booleanPreferencesKey("music_video_sync_enabled")
        val KEY_VIDEO_HOLD_SPEED_PERCENT = intPreferencesKey("video_hold_speed_percent")
        val KEY_MUSIC_VIDEO_CAPTURE_SUBTITLES = booleanPreferencesKey("music_video_capture_subtitles")
        val KEY_MUSIC_VIDEO_STRETCH_ENABLED = booleanPreferencesKey("music_video_stretch_enabled")
        val KEY_MUSIC_VIDEO_ORIENTATION = intPreferencesKey("music_video_orientation")
        val KEY_MUSIC_VIDEO_FULLSCREEN_BUTTON_ENABLED = booleanPreferencesKey("music_video_fullscreen_button_enabled")
        val KEY_MUSIC_VIDEO_LONG_PRESS_INFO_ENABLED = booleanPreferencesKey("music_video_long_press_info_enabled")
        val KEY_MUSIC_VIDEO_LONG_PRESS_IMMERSIVE_LYRICS_ENABLED = booleanPreferencesKey("music_video_long_press_immersive_lyrics_enabled")
        val KEY_MUSIC_VIDEO_IMMERSIVE_LYRICS_HIDE_SYSTEM_BARS = booleanPreferencesKey("music_video_immersive_lyrics_hide_system_bars")
        val KEY_MUSIC_VIDEO_OFFSETS_JSON = stringPreferencesKey("music_video_offsets_json")
        val KEY_DYNAMIC_COVER_CUSTOM_FOLDERS = stringPreferencesKey("dynamic_cover_custom_folders")
        val KEY_MUSIC_VIDEO_CUSTOM_FOLDERS = stringPreferencesKey("music_video_custom_folders")
        val KEY_SHOW_LOCAL_MV_IN_LISTS = booleanPreferencesKey("show_local_mv_in_lists")
        val KEY_SHOW_ONLINE_MV_IN_LISTS = booleanPreferencesKey("show_online_mv_in_lists")
        val KEY_ARTIST_COVER_FOLDER_URI = stringPreferencesKey("artist_cover_folder_uri")
        val KEY_ARTIST_WORDMARK_FOLDER_URI = stringPreferencesKey("artist_wordmark_folder_uri")
        val KEY_ALBUM_CASE_EFFECT = booleanPreferencesKey("album_case_effect")
        val KEY_ARTIST_COVER_DOWNLOAD_FOLDER_URI = stringPreferencesKey("artist_cover_download_folder_uri")
        val KEY_ARTIST_COVER_CAROUSEL = booleanPreferencesKey("artist_cover_carousel")
        val KEY_ARTIST_IMAGE_DOWNLOAD = intPreferencesKey("artist_image_download")
        val KEY_ARTIST_WORDMARK_DOWNLOAD = intPreferencesKey("artist_wordmark_download")
        val KEY_ARTIST_IMAGE_SOURCES = stringPreferencesKey("artist_image_sources")
        val KEY_ARTIST_IMAGE_REGION = stringPreferencesKey("artist_image_region")
        val KEY_ARTIST_SPOTIFY_REGION = stringPreferencesKey("artist_spotify_region")
        val KEY_SPOTIFY_CLIENT_ID = stringPreferencesKey("spotify_client_id")
        val KEY_SPOTIFY_CLIENT_SECRET = stringPreferencesKey("spotify_client_secret")
        const val BG_EFFECT_OS2 = 0
        const val BG_EFFECT_OS3 = 1
        const val BG_EFFECT_OS1 = 2

        const val TOP_BAR_BLUR_OFF = 0
        const val TOP_BAR_BLUR_GAUSSIAN = 1
        const val TOP_BAR_BLUR_PROGRESSIVE = 2
        val KEY_TOP_BAR_BLUR_STYLE = intPreferencesKey("top_bar_blur_style")

        val KEY_STARTUP_POSTER_ENABLED = booleanPreferencesKey("startup_poster_enabled")
        val KEY_STARTUP_POSTER_URI = stringPreferencesKey("startup_poster_uri")
        val KEY_STARTUP_POSTER_DURATION_MS = intPreferencesKey("startup_poster_duration_ms")
        val KEY_BG_EFFECT_VERSION = intPreferencesKey("bg_effect_version")
        val KEY_APP_WALLPAPER_ENABLED = booleanPreferencesKey("app_wallpaper_enabled")
        val KEY_APP_WALLPAPER_URI = stringPreferencesKey("app_wallpaper_uri")
        val KEY_APP_WALLPAPER_OPACITY = intPreferencesKey("app_wallpaper_opacity")
        val KEY_APP_WALLPAPER_DIM = intPreferencesKey("app_wallpaper_dim")
        val KEY_APP_WALLPAPER_CONTENT_OVERLAY = intPreferencesKey("app_wallpaper_content_overlay")
        val KEY_APP_NOW_PLAYING_FLOW_BACKGROUND = booleanPreferencesKey("app_now_playing_flow_background")
        val KEY_PLAYER_BACKGROUND_ENABLED = booleanPreferencesKey("player_background_enabled")
        val KEY_PLAYER_BACKGROUND_URI = stringPreferencesKey("player_background_uri")
        val KEY_PLAYER_BACKGROUND_OPACITY = intPreferencesKey("player_background_opacity")
        val KEY_PLAYER_BACKGROUND_DIM = intPreferencesKey("player_background_dim")
        val KEY_PLAYER_BEAUTIFUL_LYRICS_BACKGROUND = booleanPreferencesKey("player_beautiful_lyrics_background")
        val KEY_PLAYER_BEAUTIFUL_LYRICS_SPEED = intPreferencesKey("player_beautiful_lyrics_speed")
        val KEY_PLAYER_BEAUTIFUL_LYRICS_BLUR = intPreferencesKey("player_beautiful_lyrics_blur")
        val KEY_PLAYER_BEAUTIFUL_LYRICS_BRIGHTNESS = intPreferencesKey("player_beautiful_lyrics_brightness")
        val KEY_HI_RES_LOGO_ENABLED = booleanPreferencesKey("hi_res_logo_enabled")
        val KEY_HI_RES_LOGO_URI = stringPreferencesKey("hi_res_logo_uri")
        val KEY_MCP_SERVER_ENABLED = booleanPreferencesKey("mcp_server_enabled")
        val KEY_WEB_MUSIC_SERVER_ENABLED = booleanPreferencesKey("web_music_server_enabled")
        val KEY_PLAYLIST_SPECIAL_ENTRIES_VISIBLE = booleanPreferencesKey("playlist_special_entries_visible")
        val KEY_PLAYLIST_CUSTOM_ORDER = stringPreferencesKey("playlist_custom_order")
        val KEY_FOLDER_PLAYLIST_CUSTOM_ORDER = stringPreferencesKey("folder_playlist_custom_order")
        val KEY_SHOW_PLAY_NEXT_IN_LISTS = booleanPreferencesKey("show_play_next_in_lists")
        val KEY_LIST_QUALITY_DISPLAY_MODE = intPreferencesKey("list_quality_display_mode")
        val KEY_SHOW_REMOVE_FROM_PLAYLIST_BUTTON = booleanPreferencesKey("show_remove_from_playlist_button")
        val KEY_EXCLUDE_SEARCH_RESULTS_FROM_PLAYLIST = booleanPreferencesKey("exclude_search_results_from_playlist")
        val KEY_PLAYLIST_SHOW_RATING_FILTER = booleanPreferencesKey("playlist_show_rating_filter")
        val KEY_PLAYLIST_SHOW_FAVORITE_FILTER = booleanPreferencesKey("playlist_show_favorite_filter")
        val KEY_LIBRARY_SHOW_RATING_FILTER = booleanPreferencesKey("library_show_rating_filter")
        val KEY_SEARCH_CLICK_PLAYBACK_MODE = intPreferencesKey("search_click_playback_mode")
        val KEY_AUTO_SHOW_SEARCH_KEYBOARD = booleanPreferencesKey("auto_show_search_keyboard")
        val KEY_SEARCH_REOPEN_BEHAVIOR = intPreferencesKey("search_reopen_behavior")
        val KEY_SETTINGS_SEARCH_HISTORY = stringPreferencesKey("settings_search_history")
        val KEY_PLAY_NEXT_MODE = intPreferencesKey("play_next_mode")
        val KEY_ADD_TO_PLAYLIST_APPEND_TO_END = booleanPreferencesKey("add_to_playlist_append_to_end")
        val KEY_LYRIC_SHARE_CUSTOM_INFO = stringPreferencesKey("lyric_share_custom_info")
        val KEY_LYRIC_SHARE_EXPORT_FOLDER_URI = stringPreferencesKey("lyric_share_export_folder_uri")
        val KEY_LYRIC_SHARE_USE_LYRIC_FONT = booleanPreferencesKey("lyric_share_use_lyric_font")
        val KEY_SHOW_ALBUM_ARTISTS = booleanPreferencesKey("show_album_artists")
        val KEY_SHOW_ARTIST_INTRODUCTION = booleanPreferencesKey("show_artist_introduction")
        val KEY_ARTIST_BIO_DOWNLOAD = intPreferencesKey("artist_bio_download")
        val KEY_ARTIST_BIO_LASTFM_LANG = stringPreferencesKey("artist_bio_lastfm_lang")
        val KEY_ARTIST_BIO_SOURCE = stringPreferencesKey("artist_bio_source")
        val KEY_ARTIST_BIO_MATCH_RULES = stringPreferencesKey("artist_bio_match_rules")
        val KEY_METADATA_EDITOR_ID = stringPreferencesKey("metadata_editor_id")
        val KEY_METADATA_EDITOR_KEEP_MODIFIED_TIME = booleanPreferencesKey("metadata_editor_keep_modified_time")
        val KEY_NETEASE_KEY_EDITOR_KEEP_MODIFIED_TIME = booleanPreferencesKey("netease_key_editor_keep_modified_time")
        val KEY_LYRIC_TIMING_EDITOR_ID = stringPreferencesKey("lyric_timing_editor_id")
        val KEY_SPECTRUM_VIEWER_ID = stringPreferencesKey("spectrum_viewer_id")
        val KEY_EXTERNAL_AUDIO_TOOL_CUSTOM_APPS = stringPreferencesKey("external_audio_tool_custom_apps")
        const val SLEEP_TIMER_MAX_HOURS = 6
        const val SLEEP_TIMER_MIN_MINUTES = 1
        const val SLEEP_TIMER_MAX_MINUTES = SLEEP_TIMER_MAX_HOURS * 60 + 59
        val KEY_SLEEP_TIMER_CUSTOM_MINUTES = intPreferencesKey("sleep_timer_custom_minutes")
        val KEY_SLEEP_TIMER_STOP_AFTER_CURRENT = booleanPreferencesKey("sleep_timer_stop_after_current")
        val KEY_SHORTCUT_LIBRARY_LABEL = stringPreferencesKey("shortcut_library_label")
        val KEY_SHORTCUT_PLAYLISTS_LABEL = stringPreferencesKey("shortcut_playlists_label")
        val KEY_SHORTCUT_FOLDER_LABEL = stringPreferencesKey("shortcut_folder_label")
        val KEY_APP_SHORTCUT_ORDER = stringPreferencesKey("app_shortcut_order")
        val KEY_WEBDAV_URL = stringPreferencesKey("webdav_url")
        val KEY_WEBDAV_USERNAME = stringPreferencesKey("webdav_username")
        val KEY_WEBDAV_PASSWORD = stringPreferencesKey("webdav_password")
        val KEY_WEBDAV_CUSTOM_HEADERS = stringPreferencesKey("webdav_custom_headers")
        val KEY_WEBDAV_LAST_URL = stringPreferencesKey("webdav_last_url")
        val KEY_WEBDAV_BACKUP_URL = stringPreferencesKey("webdav_backup_url")
        val KEY_WEBDAV_BACKUP_PATH = stringPreferencesKey("webdav_backup_path")
        val KEY_WEBDAV_BACKUP_USERNAME = stringPreferencesKey("webdav_backup_username")
        val KEY_WEBDAV_BACKUP_PASSWORD = stringPreferencesKey("webdav_backup_password")
        val KEY_WEBDAV_AUTO_BACKUP_ENABLED = booleanPreferencesKey("webdav_auto_backup_enabled")
        val KEY_WEBDAV_AUTO_BACKUP_INTERVAL_HOURS = intPreferencesKey("webdav_auto_backup_interval_hours")
        val KEY_WEBDAV_AUTO_BACKUP_LAST_AT = stringPreferencesKey("webdav_auto_backup_last_at")
        val KEY_WEBDAV_RESTORE_DEFAULT_TYPES = stringPreferencesKey("webdav_restore_default_types")
        val KEY_WEBDAV_UPLOAD_TYPES = stringPreferencesKey("webdav_upload_types")
        val KEY_WEBDAV_RESTORE_LAST_SEEN_AT = stringPreferencesKey("webdav_restore_last_seen_at")
        val KEY_MUSICFREE_PLUGINS_JSON = stringPreferencesKey("musicfree_plugins_json")
        val KEY_MUSICFREE_SELECTED_PLUGIN_ID = stringPreferencesKey("musicfree_selected_plugin_id")
        val KEY_ONLINE_PLAYBACK_QUALITY = stringPreferencesKey("online_playback_quality")
        val KEY_NETEASE_DOWNLOAD_QUALITY = stringPreferencesKey("netease_download_quality")
        val KEY_NETEASE_MV_RESOLUTION = intPreferencesKey("netease_mv_resolution")
        val KEY_NETEASE_MV_DOWNLOAD_RESOLUTION = intPreferencesKey("netease_mv_download_resolution")
        val KEY_NETEASE_QUALITY = stringPreferencesKey("netease_quality")
        val KEY_NETEASE_PLAYBACK_PROVIDER = stringPreferencesKey("netease_playback_provider")
        val KEY_LX_SOURCE_URL = stringPreferencesKey("lx_source_url")
        val KEY_LX_SOURCE_NAME = stringPreferencesKey("lx_source_name")
        val KEY_LX_SOURCE_SCRIPT = stringPreferencesKey("lx_source_script")
        val KEY_LX_SOURCES_JSON = stringPreferencesKey("lx_sources_json")
        val KEY_LX_SELECTED_SOURCE_ID = stringPreferencesKey("lx_selected_source_id")
        val KEY_LX_SELECTED_SEARCH_PLATFORM = stringPreferencesKey("lx_selected_search_platform")
        val KEY_ONLINE_SELECTED_PROVIDER = stringPreferencesKey("online_selected_provider")
        val KEY_NAVIDROME_URL = stringPreferencesKey("navidrome_url")
        val KEY_NAVIDROME_USERNAME = stringPreferencesKey("navidrome_username")
        val KEY_NAVIDROME_PASSWORD = stringPreferencesKey("navidrome_password")
        val KEY_EMBY_URL = stringPreferencesKey("emby_url")
        val KEY_EMBY_USERNAME = stringPreferencesKey("emby_username")
        val KEY_EMBY_TOKEN = stringPreferencesKey("emby_token")
        val KEY_EMBY_USER_ID = stringPreferencesKey("emby_user_id")
        val KEY_EMBY_SERVER_NAME = stringPreferencesKey("emby_server_name")
        val KEY_NAVIDROME_SERVERS = stringPreferencesKey("navidrome_servers")
        val KEY_NAVIDROME_ACTIVE_ID = stringPreferencesKey("navidrome_active_id")
        val KEY_OPENSUBSONIC_SERVERS = stringPreferencesKey("opensubsonic_servers")
        val KEY_OPENSUBSONIC_ACTIVE_ID = stringPreferencesKey("opensubsonic_active_id")
        val KEY_EMBY_SERVERS = stringPreferencesKey("emby_servers")
        val KEY_EMBY_ACTIVE_ID = stringPreferencesKey("emby_active_id")
        const val LEGACY_NAVIDROME_SERVER_ID = "navidrome-legacy"
        const val LEGACY_EMBY_SERVER_ID = "emby-legacy"
        val KEY_OPENAI_API_KEY = stringPreferencesKey("openai_api_key")
        val KEY_OPENAI_BASE_URL = stringPreferencesKey("openai_base_url")
        val KEY_OPENAI_MODEL = stringPreferencesKey("openai_model")
        val KEY_AI_API_PROTOCOL = intPreferencesKey("ai_api_protocol")
        val KEY_OPEN_PLAYER_ON_PLAY = booleanPreferencesKey("online_auto_open_player")
        val KEY_OPEN_PLAYER_FROM_NOTIFICATION = booleanPreferencesKey("open_player_from_notification")
        val KEY_STARTUP_AUTO_PLAY = booleanPreferencesKey("startup_auto_play")
        val KEY_STARTUP_PLAY_MODE = intPreferencesKey("startup_play_mode")
        // Open the app straight into the now-playing surface (settings → 底部导航 → 启动页).
        val KEY_STARTUP_OPEN_PLAYER = booleanPreferencesKey("startup_open_player")
        val KEY_BLUETOOTH_AUTO_PLAY = booleanPreferencesKey("bluetooth_auto_play")
        val KEY_LYRIC_FONT_NAME = stringPreferencesKey("lyric_font_name")
        val KEY_LYRIC_FONT_PATH = stringPreferencesKey("lyric_font_path")
        val KEY_LYRIC_WESTERN_FONT_NAME = stringPreferencesKey("lyric_western_font_name")
        val KEY_LYRIC_WESTERN_FONT_PATH = stringPreferencesKey("lyric_western_font_path")
        val KEY_LYRIC_CJK_FONT_NAME = stringPreferencesKey("lyric_cjk_font_name")
        val KEY_LYRIC_CJK_FONT_PATH = stringPreferencesKey("lyric_cjk_font_path")
        val KEY_GLOBAL_WESTERN_FONT_NAME = stringPreferencesKey("global_western_font_name")
        val KEY_GLOBAL_WESTERN_FONT_PATH = stringPreferencesKey("global_western_font_path")
        val KEY_GLOBAL_CJK_FONT_NAME = stringPreferencesKey("global_cjk_font_name")
        val KEY_GLOBAL_CJK_FONT_PATH = stringPreferencesKey("global_cjk_font_path")
        val KEY_LYRIC_ORIGINAL_WESTERN_FONT_NAME = stringPreferencesKey("lyric_original_western_font_name")
        val KEY_LYRIC_ORIGINAL_WESTERN_FONT_PATH = stringPreferencesKey("lyric_original_western_font_path")
        val KEY_LYRIC_ORIGINAL_CJK_FONT_NAME = stringPreferencesKey("lyric_original_cjk_font_name")
        val KEY_LYRIC_ORIGINAL_CJK_FONT_PATH = stringPreferencesKey("lyric_original_cjk_font_path")
        val KEY_LYRIC_TRANSLATION_WESTERN_FONT_NAME = stringPreferencesKey("lyric_translation_western_font_name")
        val KEY_LYRIC_TRANSLATION_WESTERN_FONT_PATH = stringPreferencesKey("lyric_translation_western_font_path")
        val KEY_LYRIC_TRANSLATION_CJK_FONT_NAME = stringPreferencesKey("lyric_translation_cjk_font_name")
        val KEY_LYRIC_TRANSLATION_CJK_FONT_PATH = stringPreferencesKey("lyric_translation_cjk_font_path")
        val KEY_LYRIC_FONT_WEIGHT = intPreferencesKey("lyric_font_weight")
        val KEY_LYRIC_FONT_SCALE = intPreferencesKey("lyric_font_scale")
        val KEY_LYRIC_SECONDARY_FONT_SCALE = intPreferencesKey("lyric_secondary_font_scale")
        val KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE = intPreferencesKey("lyric_compact_background_text_size")
        val KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE = intPreferencesKey("lyric_wide_background_text_size")
        val KEY_LYRIC_PRONUNCIATION_WORD_ALIGNED = booleanPreferencesKey("lyric_pronunciation_word_aligned")
        val KEY_LYRIC_COMPACT_PRIMARY_TEXT_SIZE = intPreferencesKey("lyric_compact_primary_text_size")
        val KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE = intPreferencesKey("lyric_compact_secondary_text_size")
        val KEY_LYRIC_WIDE_PRIMARY_TEXT_SIZE = intPreferencesKey("lyric_wide_primary_text_size")
        val KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE = intPreferencesKey("lyric_wide_secondary_text_size")
        val KEY_LYRIC_FONT_ITALIC = booleanPreferencesKey("lyric_font_italic")
        val KEY_LYRIC_FONT_APPLY_TO_PAGE = booleanPreferencesKey("lyric_font_apply_to_page")
        val KEY_LYRIC_FONT_APPLY_TO_DESKTOP = booleanPreferencesKey("lyric_font_apply_to_desktop")
        val KEY_LYRIC_PERSPECTIVE_EFFECT = booleanPreferencesKey("lyric_perspective_effect")
        val KEY_LYRIC_PERSPECTIVE_Y_ANGLE = intPreferencesKey("lyric_perspective_y_angle")
        val KEY_SCAN_INCLUDE_FOLDERS = stringPreferencesKey("scan_include_folders")
        val KEY_SCAN_EXCLUDE_FOLDERS = stringPreferencesKey("scan_exclude_folders")
        val KEY_USB_FOLDER_URIS = stringPreferencesKey("usb_folder_uris")
        val KEY_USE_ANDROID_MEDIA_LIBRARY = booleanPreferencesKey("use_android_media_library")
        val KEY_FULL_TAG_SEARCH_ENABLED = booleanPreferencesKey("full_tag_search_enabled")
        val KEY_FULL_TAG_SEARCH_PROMPT_HANDLED = booleanPreferencesKey("full_tag_search_prompt_handled")
        val KEY_COVER_EXPORT_FOLDER_URI = stringPreferencesKey("cover_export_folder_uri")
        val KEY_SEARCH_ALL_CATEGORY_TYPES = stringPreferencesKey("search_all_category_types")
        val KEY_SEARCH_ALL_CATEGORY_TYPES_VERSION = intPreferencesKey("search_all_category_types_version")
        val KEY_SEARCH_ALL_SONG_MATCH_TYPES = stringPreferencesKey("search_all_song_match_types")
        val KEY_SONG_RATING_DISPLAY_MODE = intPreferencesKey("song_rating_display_mode")
        val KEY_INITIAL_SCAN_PROMPT_HANDLED = booleanPreferencesKey("initial_scan_prompt_handled")
        val KEY_LOCAL_PLAYLIST_SCAN_PROMPT_HANDLED = booleanPreferencesKey("local_playlist_scan_prompt_handled")
        val KEY_ARTIST_SEPARATORS = stringPreferencesKey("artist_separators")
        val KEY_ARTIST_PROTECTED_NAMES = stringPreferencesKey("artist_protected_names")
        val KEY_PARSE_FEATURED_ARTISTS = booleanPreferencesKey("parse_featured_artists")
        val KEY_GENRE_SEPARATORS = stringPreferencesKey("genre_separators")
        val KEY_GENRE_PROTECTED_NAMES = stringPreferencesKey("genre_protected_names")
        val KEY_TAG_IGNORE_CASE = booleanPreferencesKey("tag_ignore_case")
        val KEY_ALBUM_MERGE_FIELDS = stringPreferencesKey("album_merge_fields")
        val KEY_DECODER_MODE = intPreferencesKey("decoder_mode")
        val KEY_AUDIO_OUTPUT_BACKEND = intPreferencesKey("audio_output_backend")
        val KEY_AUDIO_OUTPUT_BIT_DEPTH = intPreferencesKey("audio_output_bit_depth")
        val KEY_AUDIO_OUTPUT_SAMPLE_RATE = intPreferencesKey("audio_output_sample_rate")
        val KEY_SORT_LIBRARY_SONG = intPreferencesKey("sort_library_song")
        val KEY_SORT_ALBUM_LIST = intPreferencesKey("sort_album_list")
        val KEY_SORT_ARTIST_LIST = intPreferencesKey("sort_artist_list")
        val KEY_SORT_ALBUM_DETAIL_SONG = intPreferencesKey("sort_album_detail_song")
        val KEY_SORT_ARTIST_DETAIL_SONG = intPreferencesKey("sort_artist_detail_song")
        val KEY_SORT_ARTIST_DETAIL_ALBUM = intPreferencesKey("sort_artist_detail_album")
        val KEY_SORT_FOLDER_LIST = intPreferencesKey("sort_folder_list")
        val KEY_SORT_FOLDER_DETAIL_SONG = intPreferencesKey("sort_folder_detail_song")
        val KEY_SORT_FOLDER_PLAYLIST_LIST = intPreferencesKey("sort_folder_playlist_list")
        val KEY_SORT_FOLDER_PLAYLIST_DETAIL_SONG = intPreferencesKey("sort_folder_playlist_detail_song")
        val KEY_SORT_FOLDER_PLAYLIST_DETAIL_FOLDER = intPreferencesKey("sort_folder_playlist_detail_folder")
        val KEY_SORT_PLAYLIST_LIST = intPreferencesKey("sort_playlist_list")
        val KEY_SORT_PLAYLIST_DETAIL_SONG = intPreferencesKey("sort_playlist_detail_song")
        val KEY_CATEGORY_GRID_COLUMNS = intPreferencesKey("category_grid_columns")
        val KEY_LIBRARY_SONG_GRID_COLUMNS_PHONE = intPreferencesKey("library_song_grid_columns_phone")
        val KEY_LIBRARY_SONG_GRID_COLUMNS_TABLET = intPreferencesKey("library_song_grid_columns_tablet")
        val KEY_LIBRARY_SONG_GRID = booleanPreferencesKey("library_song_grid")
        val KEY_LIBRARY_SONG_LAYOUT = intPreferencesKey("library_song_layout")
        val KEY_LIBRARY_SONG_TITLE_MARQUEE = booleanPreferencesKey("library_song_title_marquee")
        // 0 = only the on-device log, 1 = only Last.fm, 2 = merge both timelines.
        val KEY_LISTENING_HISTORY_SOURCE = intPreferencesKey("listening_history_source")
        val KEY_RECENT_PLAYBACK_LIMITS = stringPreferencesKey("recent_playback_limits")
        // Music-memories cards: history_count + per-ranking-card range/count, e.g.
        // "history_count=20,duration_range=all,duration_count=10,count_range=all,count_count=10".
        val KEY_ANALYTICS_CARD_CONFIG = stringPreferencesKey("analytics_card_config")
        val KEY_RECENT_PLAYBACK_SHOW_DATES = stringPreferencesKey("recent_playback_show_dates")
        val KEY_RECENT_PLAYBACK_COLLECTION_TYPES = stringPreferencesKey("recent_playback_collection_types")
        val KEY_RECENT_PLAYBACK_FOLDER_TYPES = stringPreferencesKey("recent_playback_folder_types")
        val KEY_RECENT_PLAYBACK_MV_TYPES = stringPreferencesKey("recent_playback_mv_types")
        val KEY_HOME_FEATURE_WALLPAPER_URI = stringPreferencesKey("home_feature_wallpaper_uri")
        // This URI points to device-local app storage. Legacy JSON excludes the path; ZIP backups
        // carry the referenced image and restore it into the target app's private directory.
        const val BACKUP_EXCLUDED_HOME_FEATURE_WALLPAPER_URI = "home_feature_wallpaper_uri"
        val KEY_HOME_AI_MIX_VISIBLE = booleanPreferencesKey("home_ai_mix_visible")
        val KEY_CONTINUE_PLAYBACK_ROW_VISIBLE = booleanPreferencesKey("continue_playback_row_visible")
        val KEY_LIBRARY_CONTINUE_PLAYBACK_ROW_VISIBLE = booleanPreferencesKey("library_continue_playback_row_visible")
        val KEY_CATEGORY_CONTINUE_PLAYBACK_ROW_VISIBLE = booleanPreferencesKey("category_continue_playback_row_visible")
        val KEY_HOME_RECENT_SECTION_MODE = intPreferencesKey("home_recent_section_mode")
        val KEY_HOME_SECTION_ORDER_UPDATED = booleanPreferencesKey("home_section_order_updated")
        val KEY_HOME_SECTION_ORDER = stringPreferencesKey("home_section_order")
        val KEY_HOME_HIDDEN_SECTIONS = stringPreferencesKey("home_hidden_sections")
        val KEY_HOME_TOP_BAR_ACTION_ORDER = stringPreferencesKey("home_top_bar_action_order")
        val KEY_HOME_HIDDEN_TOP_BAR_ACTIONS = stringPreferencesKey("home_hidden_top_bar_actions")
        val KEY_HOME_SHORTCUT_ITEMS = stringPreferencesKey("home_shortcut_items")
        val KEY_CUSTOM_METADATA_CATEGORIES = stringPreferencesKey("custom_metadata_categories")
        val KEY_CUSTOM_FIELD_LABELS = stringPreferencesKey("custom_field_labels")
        val KEY_HOME_FEATURE_ITEMS = stringPreferencesKey("home_feature_items")
        val KEY_HOME_POSTER_WALL_CONFIGURED = booleanPreferencesKey("home_poster_wall_configured")
        val KEY_POSTER_WALL_INFINITE_SCROLL = booleanPreferencesKey("poster_wall_infinite_scroll")
        val KEY_POSTER_WALL_LYRIC_STYLE = intPreferencesKey("poster_wall_lyric_style")
        // Highest PosterLyricStyle ordinal (Orbit..Flow = 0..5). Bumping the enum without
        // raising this bound silently clamps newly added styles back to Sonnet (#781).
        const val POSTER_WALL_LYRIC_STYLE_MAX = 5
        val KEY_HOME_LIBRARY_TILE_ORDER = stringPreferencesKey("home_library_tile_order")
        val KEY_HOME_HIDDEN_LIBRARY_TILES = stringPreferencesKey("home_hidden_library_tiles")
        val KEY_HOME_ONLINE_TILE_ORDER = stringPreferencesKey("home_online_tile_order")
        val KEY_HOME_HIDDEN_ONLINE_TILES = stringPreferencesKey("home_hidden_online_tiles")
        val KEY_FOLDER_PLAYLISTS = stringPreferencesKey("folder_playlists")
        val KEY_HOME_TILE_PIN_BUTTONS_VISIBLE = booleanPreferencesKey("home_tile_pin_buttons_visible")
        val KEY_NOTIFICATION_PERMISSION_PROMPT_HANDLED = booleanPreferencesKey("notification_permission_prompt_handled")
        val KEY_LOCAL_NETWORK_PERMISSION_PROMPT_HANDLED = booleanPreferencesKey("local_network_permission_prompt_handled")
        val KEY_ALL_FILES_ACCESS_PROMPT_HANDLED = booleanPreferencesKey("all_files_access_prompt_handled")

        const val RECENT_PLAYBACK_UNLIMITED = 0
        const val DEFAULT_RECENT_PLAYBACK_LIMIT = 100
        const val DEFAULT_RECENT_PLAYBACK_SHOW_DATE = true
        const val DEFAULT_RECENT_PLAYBACK_COLLECTION_TYPES =
            "playlist,artist,album,folder,folder_playlists,year,genre,composer,arranger,lyricist,producer"

        const val LYRIC_FONT_SCALE_MIN = 75
        const val LYRIC_FONT_SCALE_PHONE_MAX = 125
        const val LYRIC_FONT_SCALE_WIDE_MAX = 150
        const val LYRIC_FONT_SCALE_ULTRA_WIDE_MAX = 175
        const val LYRIC_SECONDARY_FONT_SCALE_MIN = 75
        const val LYRIC_SECONDARY_FONT_SCALE_PHONE_MAX = 135
        const val LYRIC_SECONDARY_FONT_SCALE_WIDE_MAX = 135
        const val LYRIC_SECONDARY_FONT_SCALE_ULTRA_WIDE_MAX = 150

        const val LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MIN_SP = 20
        const val LYRIC_COMPACT_PRIMARY_TEXT_SIZE_DEFAULT_SP = 32
        const val LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MAX_SP = 42
        const val LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MIN_SP = 12
        const val LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP = 16
        const val LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MAX_SP = 24
        const val LYRIC_WIDE_PRIMARY_TEXT_SIZE_MIN_SP = 24
        const val LYRIC_WIDE_PRIMARY_TEXT_SIZE_DEFAULT_SP = 32
        const val LYRIC_WIDE_PRIMARY_TEXT_SIZE_MAX_SP = 54
        const val LYRIC_WIDE_SECONDARY_TEXT_SIZE_MIN_SP = 12
        const val LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP = 16
        const val LYRIC_WIDE_SECONDARY_TEXT_SIZE_MAX_SP = 30

        val KEY_BLUETOOTH_LYRIC_ENABLED = booleanPreferencesKey("bluetooth_lyric_enabled")
        val KEY_BLUETOOTH_LYRIC_TRANSLATION = booleanPreferencesKey("bluetooth_lyric_translation")
        val KEY_BLUETOOTH_LYRIC_PRONUNCIATION = booleanPreferencesKey("bluetooth_lyric_pronunciation")
        val KEY_COLOROS_LOCK_SCREEN_LYRIC_ENABLED = booleanPreferencesKey("coloros_lock_screen_lyric_enabled")
        val KEY_COLOROS_LOCK_SCREEN_LYRIC_MODE = intPreferencesKey("coloros_lock_screen_lyric_mode")

        const val SHUFFLE_MODE_PSEUDO = 0
        const val SHUFFLE_MODE_TRUE_RANDOM = 1
        const val REPLAY_GAIN_OFF = 0
        const val REPLAY_GAIN_TRACK = 1
        const val REPLAY_GAIN_ALBUM = 2
        const val REPLAY_GAIN_AUTO = 3
        const val PLAYER_TITLE_POSITION_BELOW_COVER = 0
        const val PLAYER_TITLE_POSITION_ABOVE_COVER = 1
        const val PLAYER_PAGE_STYLE_HALCYON = 0
        const val PLAYER_PAGE_STYLE_APPLE_MUSIC = 1
        const val PLAYER_PAGE_STYLE_IMMERSIVE_LYRICS = 2
        const val PLAYER_PAGE_STYLE_VINYL_TURNTABLE = 3
        const val PLAYER_PAGE_STYLE_FAN_CARDS = 4
        const val PLAYER_PAGE_STYLE_CINEMASCOPE = 5
        const val PLAYER_PAGE_STYLE_SIGNAL = 6
        const val PLAYER_PAGE_STYLE_EDITORIAL = 7
        const val DEFAULT_PLAYER_PAGE_STYLE = PLAYER_PAGE_STYLE_HALCYON
        const val PLAYER_PROGRESS_STYLE_GLOW = 0
        const val PLAYER_PROGRESS_STYLE_WAVEFORM = 1
        const val PLAYER_PROGRESS_STYLE_SEGMENTS = 2
        const val DEFAULT_PLAYER_PROGRESS_STYLE = PLAYER_PROGRESS_STYLE_GLOW
        const val DEFAULT_PLAYER_WAVEFORM_SCALE_ANIMATION = true
        /** Waveform density/peak height are percentages of the original renderer's geometry. */
        const val DEFAULT_PLAYER_WAVEFORM_DENSITY = 100
        const val MIN_PLAYER_WAVEFORM_DENSITY = 50
        const val MAX_PLAYER_WAVEFORM_DENSITY = 200
        const val DEFAULT_PLAYER_WAVEFORM_PEAK_HEIGHT = 100
        const val MIN_PLAYER_WAVEFORM_PEAK_HEIGHT = 50
        const val MAX_PLAYER_WAVEFORM_PEAK_HEIGHT = 150
        const val AUDIO_VISUALIZER_STYLE_FLOW = 0
        const val AUDIO_VISUALIZER_STYLE_RAWS_SPECTRUM = 1
        const val AUDIO_VISUALIZER_STYLE_PARTICLES = 2
        const val AUDIO_VISUALIZER_STYLE_STRINGS = 3
        const val AUDIO_VISUALIZER_STYLE_CLASSIC_BARS = 4
        const val AUDIO_VISUALIZER_STYLE_WATER_RIPPLE = 5
        /** RawS Music foreground artwork spectrum, drawn inside the album cover. */
        const val AUDIO_VISUALIZER_STYLE_COVER_OVERLAY = 6
        const val DEFAULT_AUDIO_VISUALIZER_STYLE = AUDIO_VISUALIZER_STYLE_FLOW
        /** Percent of the default visualizer height (the flow curve's 25% of the player height). */
        const val DEFAULT_AUDIO_VISUALIZER_HEIGHT = 100
        const val MIN_AUDIO_VISUALIZER_HEIGHT = 50
        const val MAX_AUDIO_VISUALIZER_HEIGHT = 200
        const val PLAYER_LANDSCAPE_STYLE_WIDE = 0
        const val PLAYER_LANDSCAPE_STYLE_COVER_FLOW = 2
        const val PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO = 3
        const val PLAYER_LANDSCAPE_STYLE_CLASSIC_SPLIT = 4
        const val PLAYER_LANDSCAPE_STYLE_COVER_CLOCK = 5
        const val DEFAULT_PLAYER_LANDSCAPE_STYLE = PLAYER_LANDSCAPE_STYLE_WIDE
        const val PLAYER_CLOCK_COLOR_COVER = 0
        const val PLAYER_CLOCK_COLOR_WHITE = 1
        const val PLAYER_CLOCK_COLOR_LIGHT_GRAY = 2
        const val DEFAULT_PLAYER_CLOCK_COLOR = PLAYER_CLOCK_COLOR_COVER

        fun normalizePlayerClockColor(color: Int?): Int = when (color) {
            PLAYER_CLOCK_COLOR_COVER, PLAYER_CLOCK_COLOR_WHITE, PLAYER_CLOCK_COLOR_LIGHT_GRAY -> color
            else -> DEFAULT_PLAYER_CLOCK_COLOR
        }

        fun normalizePlayerLandscapeStyle(style: Int?): Int = when (style) {
            PLAYER_LANDSCAPE_STYLE_WIDE,
            PLAYER_LANDSCAPE_STYLE_COVER_FLOW,
            PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO,
            PLAYER_LANDSCAPE_STYLE_CLASSIC_SPLIT,
            PLAYER_LANDSCAPE_STYLE_COVER_CLOCK -> style
            else -> DEFAULT_PLAYER_LANDSCAPE_STYLE
        }

        fun normalizePlayerPageStyle(style: Int?): Int = when (style) {
            PLAYER_PAGE_STYLE_HALCYON,
            PLAYER_PAGE_STYLE_APPLE_MUSIC,
            PLAYER_PAGE_STYLE_IMMERSIVE_LYRICS,
            PLAYER_PAGE_STYLE_VINYL_TURNTABLE,
            PLAYER_PAGE_STYLE_FAN_CARDS,
            PLAYER_PAGE_STYLE_CINEMASCOPE,
            PLAYER_PAGE_STYLE_SIGNAL,
            PLAYER_PAGE_STYLE_EDITORIAL -> style
            else -> DEFAULT_PLAYER_PAGE_STYLE
        }

        const val SEARCH_REOPEN_SELECT = 0
        const val SEARCH_REOPEN_CLEAR = 1
        const val SEARCH_REOPEN_KEEP = 2
        const val DEFAULT_SEARCH_REOPEN_BEHAVIOR = SEARCH_REOPEN_CLEAR

        fun normalizeSearchReopenBehavior(behavior: Int?): Int = when (behavior) {
            SEARCH_REOPEN_SELECT,
            SEARCH_REOPEN_CLEAR,
            SEARCH_REOPEN_KEEP -> behavior
            else -> DEFAULT_SEARCH_REOPEN_BEHAVIOR
        }

        fun normalizePlayerProgressStyle(style: Int?): Int = when (style) {
            PLAYER_PROGRESS_STYLE_GLOW,
            PLAYER_PROGRESS_STYLE_WAVEFORM,
            PLAYER_PROGRESS_STYLE_SEGMENTS -> style
            else -> DEFAULT_PLAYER_PROGRESS_STYLE
        }

        fun normalizePlayerWaveformDensity(percent: Int?): Int =
            percent?.coerceIn(MIN_PLAYER_WAVEFORM_DENSITY, MAX_PLAYER_WAVEFORM_DENSITY)
                ?: DEFAULT_PLAYER_WAVEFORM_DENSITY

        fun normalizePlayerWaveformPeakHeight(percent: Int?): Int =
            percent?.coerceIn(MIN_PLAYER_WAVEFORM_PEAK_HEIGHT, MAX_PLAYER_WAVEFORM_PEAK_HEIGHT)
                ?: DEFAULT_PLAYER_WAVEFORM_PEAK_HEIGHT

        fun normalizeAudioVisualizerStyle(style: Int?): Int = when (style) {
            AUDIO_VISUALIZER_STYLE_FLOW,
            AUDIO_VISUALIZER_STYLE_RAWS_SPECTRUM,
            AUDIO_VISUALIZER_STYLE_PARTICLES,
            AUDIO_VISUALIZER_STYLE_STRINGS,
            AUDIO_VISUALIZER_STYLE_CLASSIC_BARS,
            AUDIO_VISUALIZER_STYLE_WATER_RIPPLE,
            AUDIO_VISUALIZER_STYLE_COVER_OVERLAY -> style
            else -> DEFAULT_AUDIO_VISUALIZER_STYLE
        }

        fun normalizeAudioVisualizerHeight(percent: Int?): Int =
            percent?.coerceIn(MIN_AUDIO_VISUALIZER_HEIGHT, MAX_AUDIO_VISUALIZER_HEIGHT)
                ?: DEFAULT_AUDIO_VISUALIZER_HEIGHT

        const val SEARCH_CLICK_INSERT_NEXT = 0
        const val SEARCH_CLICK_APPEND = 1
        const val SEARCH_CLICK_REPLACE = 2
        const val DEFAULT_SEARCH_CLICK_PLAYBACK_MODE = SEARCH_CLICK_INSERT_NEXT

        fun normalizeSearchClickPlaybackMode(mode: Int?): Int = when (mode) {
            SEARCH_CLICK_INSERT_NEXT,
            SEARCH_CLICK_APPEND,
            SEARCH_CLICK_REPLACE -> mode
            else -> DEFAULT_SEARCH_CLICK_PLAYBACK_MODE
        }

        const val ARTIST_BIO_DOWNLOAD_ALWAYS = 0
        const val ARTIST_BIO_DOWNLOAD_WIFI = 1
        const val ARTIST_BIO_DOWNLOAD_NEVER = 2
        const val DEFAULT_ARTIST_BIO_DOWNLOAD = ARTIST_BIO_DOWNLOAD_ALWAYS

        fun normalizeArtistBioDownload(mode: Int?): Int = when (mode) {
            ARTIST_BIO_DOWNLOAD_ALWAYS,
            ARTIST_BIO_DOWNLOAD_WIFI,
            ARTIST_BIO_DOWNLOAD_NEVER -> mode
            else -> DEFAULT_ARTIST_BIO_DOWNLOAD
        }

        const val ARTIST_IMAGE_DOWNLOAD_ALWAYS = 0
        const val ARTIST_IMAGE_DOWNLOAD_WIFI = 1
        const val ARTIST_IMAGE_DOWNLOAD_NEVER = 2
        const val DEFAULT_ARTIST_IMAGE_DOWNLOAD = ARTIST_IMAGE_DOWNLOAD_WIFI

        const val ARTIST_IMAGE_SOURCE_LASTFM = "lastfm"
        const val ARTIST_IMAGE_SOURCE_SPOTIFY = "spotify"
        const val ARTIST_IMAGE_SOURCE_NETEASE = "netease"
        const val ARTIST_IMAGE_SOURCE_KUGOU = "kugou"
        const val ARTIST_IMAGE_SOURCE_QQ = "qq"
        const val ARTIST_IMAGE_SOURCE_KUWO = "kuwo"
        val DEFAULT_ARTIST_IMAGE_SOURCES = listOf(
            ARTIST_IMAGE_SOURCE_LASTFM,
            ARTIST_IMAGE_SOURCE_SPOTIFY,
            ARTIST_IMAGE_SOURCE_NETEASE,
            ARTIST_IMAGE_SOURCE_KUGOU,
            ARTIST_IMAGE_SOURCE_QQ,
            ARTIST_IMAGE_SOURCE_KUWO
        )

        fun normalizeArtistImageDownload(mode: Int?): Int = when (mode) {
            ARTIST_IMAGE_DOWNLOAD_ALWAYS,
            ARTIST_IMAGE_DOWNLOAD_WIFI,
            ARTIST_IMAGE_DOWNLOAD_NEVER -> mode
            else -> DEFAULT_ARTIST_IMAGE_DOWNLOAD
        }

        const val ARTIST_WORDMARK_DOWNLOAD_ALWAYS = ARTIST_IMAGE_DOWNLOAD_ALWAYS
        const val ARTIST_WORDMARK_DOWNLOAD_WIFI = ARTIST_IMAGE_DOWNLOAD_WIFI
        const val ARTIST_WORDMARK_DOWNLOAD_NEVER = ARTIST_IMAGE_DOWNLOAD_NEVER
        const val DEFAULT_ARTIST_WORDMARK_DOWNLOAD = ARTIST_WORDMARK_DOWNLOAD_WIFI

        fun normalizeArtistWordmarkDownload(mode: Int?): Int = when (mode) {
            ARTIST_WORDMARK_DOWNLOAD_ALWAYS,
            ARTIST_WORDMARK_DOWNLOAD_WIFI,
            ARTIST_WORDMARK_DOWNLOAD_NEVER -> mode
            else -> DEFAULT_ARTIST_WORDMARK_DOWNLOAD
        }

        fun normalizeArtistImageSources(sources: List<String>): List<String> {
            val known = DEFAULT_ARTIST_IMAGE_SOURCES.toSet()
            return sources
                .map(String::trim)
                .filter { it in known }
                .distinct()
        }

        const val SYSTEM_BARS_MODE_SHOW_BOTH = 0
        const val SYSTEM_BARS_MODE_HIDE_STATUS = 1
        const val SYSTEM_BARS_MODE_HIDE_NAVIGATION = 2
        const val SYSTEM_BARS_MODE_HIDE_BOTH = 3
        const val PLAYER_SYSTEM_BARS_DISABLED = 0
        const val PLAYER_SYSTEM_BARS_SYNC = 1
        const val PLAYER_SYSTEM_BARS_SHOW_BOTH = 2
        const val PLAYER_SYSTEM_BARS_HIDE_STATUS = 3
        const val PLAYER_SYSTEM_BARS_HIDE_NAVIGATION = 4
        const val PLAYER_SYSTEM_BARS_HIDE_BOTH = 5
        const val DEFAULT_PLAYER_SYSTEM_BARS_MODE = PLAYER_SYSTEM_BARS_SYNC
        const val DEFAULT_SYSTEM_BARS_RESERVE_SPACE = false
        // The persisted value is intentionally named after the layout behavior.  In the UI
        // dropdown, index 0 means that Halcyon uses the pixels hidden by the system bars, while
        // index 1 means that it keeps those pixels as an empty inset.
        const val SYSTEM_BARS_HIDDEN_SPACE_USE = 0
        const val SYSTEM_BARS_HIDDEN_SPACE_NOT_USE = 1

        const val DEFAULT_APP_FONT_SCALE_PERCENT = 100
        const val APP_FONT_SCALE_MIN_PERCENT = 75
        const val APP_FONT_SCALE_MAX_PERCENT = 175
        const val DEFAULT_APP_DISPLAY_SCALE_PERCENT = 100
        const val APP_DISPLAY_SCALE_MIN_PERCENT = 80
        const val APP_DISPLAY_SCALE_MAX_PERCENT = 160

        fun resolveSystemBarsMode(storedMode: Int?, legacyHideSystemBars: Boolean): Int =
            (storedMode ?: if (legacyHideSystemBars) {
                SYSTEM_BARS_MODE_HIDE_BOTH
            } else {
                SYSTEM_BARS_MODE_SHOW_BOTH
            }).coerceIn(SYSTEM_BARS_MODE_SHOW_BOTH, SYSTEM_BARS_MODE_HIDE_BOTH)

        fun resolvePlayerSystemBarsMode(storedMode: Int?): Int =
            (storedMode ?: DEFAULT_PLAYER_SYSTEM_BARS_MODE)
                .coerceIn(PLAYER_SYSTEM_BARS_DISABLED, PLAYER_SYSTEM_BARS_HIDE_BOTH)

        fun playerSystemBarsEffectiveMode(playerMode: Int, globalMode: Int): Int = when (
            resolvePlayerSystemBarsMode(playerMode)
        ) {
            PLAYER_SYSTEM_BARS_DISABLED,
            PLAYER_SYSTEM_BARS_SHOW_BOTH -> SYSTEM_BARS_MODE_SHOW_BOTH
            PLAYER_SYSTEM_BARS_HIDE_STATUS -> SYSTEM_BARS_MODE_HIDE_STATUS
            PLAYER_SYSTEM_BARS_HIDE_NAVIGATION -> SYSTEM_BARS_MODE_HIDE_NAVIGATION
            PLAYER_SYSTEM_BARS_HIDE_BOTH -> SYSTEM_BARS_MODE_HIDE_BOTH
            else -> globalMode
        }

        const val PREVIOUS_BUTTON_PREVIOUS = 0
        const val PREVIOUS_BUTTON_REPLAY_CURRENT = 1

        const val PAUSED_SWITCH_MODE_KEEP_PAUSED = 0
        const val PAUSED_SWITCH_MODE_PLAY = 1

        const val CROSSFADE_CURVE_EQUAL_POWER = 0
        const val CROSSFADE_CURVE_LINEAR = 1
        const val CROSSFADE_CURVE_SMOOTH = 2
        const val CROSSFADE_CURVE_FLAT = 3
        const val DEFAULT_CROSSFADE_DURATION_MS = 3_000
        const val DEFAULT_PLAY_COUNT_THRESHOLD_PERCENT = 50
        const val MIN_PLAY_COUNT_THRESHOLD_PERCENT = 0
        const val MAX_PLAY_COUNT_THRESHOLD_PERCENT = 100
        const val DEFAULT_PLAY_COUNT_THRESHOLD_DURATION_MS = 180_000
        const val MIN_PLAY_COUNT_THRESHOLD_DURATION_MS = 0
        const val MAX_PLAY_COUNT_THRESHOLD_DURATION_MS = 360_000
        const val PREVIOUS_REPLAY_THRESHOLD_MS = 20_000L

        const val PLAY_NEXT_MODE_REVERSE_STACK = 0
        const val PLAY_NEXT_MODE_FORWARD_STACK = 1

        const val LISTENING_HISTORY_SOURCE_LOCAL = 0
        const val LISTENING_HISTORY_SOURCE_LAST_FM = 1
        const val LISTENING_HISTORY_SOURCE_COMBINED = 2

        const val OPLUS_LYRIC_MODE_SYSTEM = 0
        const val OPLUS_LYRIC_MODE_MODULE = 1

        const val LIVE_UPDATE_LYRIC_MODE_ORIGINAL = 0
        const val LIVE_UPDATE_LYRIC_MODE_TRANSLATION = 1
        const val LIVE_UPDATE_LYRIC_MODE_PRONUNCIATION = 2

        const val LIVE_UPDATE_LYRIC_DISPLAY_MODE_COMPACT = 0
        const val LIVE_UPDATE_LYRIC_DISPLAY_MODE_FULL = 1

        const val LIVE_UPDATE_LYRIC_SECONDARY_MODE_SONG = 0
        const val LIVE_UPDATE_LYRIC_SECONDARY_MODE_TRANSLATION = 1
        const val LIVE_UPDATE_LYRIC_SECONDARY_MODE_PRONUNCIATION = 2

        const val STARTUP_PLAY_OFF = 0
        const val STARTUP_PLAY_RANDOM = 1
        const val STARTUP_PLAY_RESUME = 2

        const val AUDIO_OUTPUT_BACKEND_AUTO = 0
        const val AUDIO_OUTPUT_BACKEND_OPENSLES = 1
        const val AUDIO_OUTPUT_BACKEND_AAUDIO = 2
        const val AUDIO_OUTPUT_BACKEND_HI_RES = 3
        const val AUDIO_OUTPUT_BACKEND_AUDIOTRACK = 4

        const val AUDIO_OUTPUT_BIT_DEPTH_AUTO = 0
        const val AUDIO_OUTPUT_BIT_DEPTH_16 = 16
        const val AUDIO_OUTPUT_BIT_DEPTH_24 = 24
        const val AUDIO_OUTPUT_BIT_DEPTH_32 = 32
        const val AUDIO_OUTPUT_BIT_DEPTH_FLOAT32 = 40

        const val AUDIO_OUTPUT_SAMPLE_RATE_AUTO = 0
        val AUDIO_OUTPUT_SAMPLE_RATES = intArrayOf(
            44_100,
            48_000,
            88_200,
            96_000,
            176_400,
            192_000,
            352_800,
            384_000
        )

        const val PLAYER_BG_THEME_FOLLOW_SYSTEM = 0
        const val PLAYER_BG_THEME_LIGHT = 1
        const val PLAYER_BG_THEME_DARK = 2
        const val DEFAULT_PLAYER_DYNAMIC_FLOW_ENABLED = true
        const val DEFAULT_PLAYER_APPLE_FLOW_SPEED = 10
        const val DEFAULT_TRANSPORT_BUTTON_OUTLINES = true
        const val DEFAULT_PLAYER_QUALITY_CHIP_OUTLINE = false
        const val DEFAULT_PLAYER_SHOW_TOTAL_DURATION = true
        const val DEFAULT_MUSIC_VIDEO_SYNC_ENABLED = true
        const val DEFAULT_MUSIC_VIDEO_STRETCH_ENABLED = false
        const val MUSIC_VIDEO_ORIENTATION_SYSTEM = 0
        const val MUSIC_VIDEO_ORIENTATION_VIDEO = 1
        const val MUSIC_VIDEO_ORIENTATION_LANDSCAPE = 2
        const val MUSIC_VIDEO_ORIENTATION_PORTRAIT = 3
        const val DEFAULT_MUSIC_VIDEO_ORIENTATION = MUSIC_VIDEO_ORIENTATION_VIDEO
        const val DEFAULT_MUSIC_VIDEO_FULLSCREEN_BUTTON_ENABLED = true
        const val DEFAULT_MUSIC_VIDEO_LONG_PRESS_INFO_ENABLED = true
        const val DEFAULT_MUSIC_VIDEO_LONG_PRESS_IMMERSIVE_LYRICS_ENABLED = false
        const val DEFAULT_MUSIC_VIDEO_IMMERSIVE_LYRICS_HIDE_SYSTEM_BARS = true
        const val PLAYER_CORNER_RADIUS_MIN_DP = 0
        const val PLAYER_CORNER_RADIUS_MAX_DP = 32
        const val DEFAULT_PLAYER_ALBUM_COVER_CORNER_RADIUS_DP = 14
        // A video surface is not guaranteed to share the Compose clip with its preview frame.
        // Keep MV playback square by default; users can still opt into rounded corners in the
        // player settings when the surface and preview have the same shape.
        const val DEFAULT_PLAYER_MUSIC_VIDEO_CORNER_RADIUS_DP = 0

        const val LYRIC_SOURCE_AUTO = 0
        const val LYRIC_SOURCE_EXTERNAL = 1
        const val LYRIC_SOURCE_EMBEDDED = 2

        // Lyric parser engine selection

        const val LYRIC_SOURCE_EMBEDDED_TTML = "embedded_ttml"
        const val LYRIC_SOURCE_EMBEDDED_PLAIN = "embedded_plain"
        const val LYRIC_SOURCE_EXTERNAL_TTML = "external_ttml"
        const val LYRIC_SOURCE_EXTERNAL_PLAIN = "external_plain"
        /** Where the online-lyrics match sheet saves a matched result (remembered as the default). */
        const val LYRIC_MATCH_SAVE_EMBEDDED = 0
        const val LYRIC_MATCH_SAVE_SIDECAR_LRC = 1
        const val LYRIC_MATCH_SAVE_SIDECAR_TTML = 2
        const val DEFAULT_LYRIC_SOURCE_PRIORITY =
            "$LYRIC_SOURCE_EMBEDDED_TTML,$LYRIC_SOURCE_EMBEDDED_PLAIN,$LYRIC_SOURCE_EXTERNAL_TTML,$LYRIC_SOURCE_EXTERNAL_PLAIN"
        const val PLAYER_PROGRESS_INFO_QUALITY = "quality"
        const val PLAYER_PROGRESS_INFO_AUDIO = "audio_info"
        const val PLAYER_PROGRESS_INFO_OUTPUT = "output_device"
        const val DEFAULT_PLAYER_PROGRESS_INFO_PRIORITY =
            "$PLAYER_PROGRESS_INFO_QUALITY,$PLAYER_PROGRESS_INFO_AUDIO,$PLAYER_PROGRESS_INFO_OUTPUT"

        const val PLAYER_FLOW_EFFECT_DARK = 0
        const val APP_LANGUAGE_SYSTEM = "system"
        // Music-library source: the whole library (songs/artists/albums/genres/years) is served from
        // local storage, or streamed from a configured Navidrome / Emby / WebDAV server.
        const val LIBRARY_SOURCE_LOCAL = "local"
        const val LIBRARY_SOURCE_NAVIDROME = "navidrome"
        const val LIBRARY_SOURCE_NETEASE = "netease"
        const val LIBRARY_SOURCE_OPENSUBSONIC = "opensubsonic"
        const val LIBRARY_SOURCE_EMBY = "emby"
        const val LIBRARY_SOURCE_WEBDAV = "webdav"
        const val LIBRARY_SOURCE_SMB = "smb"
        const val LIBRARY_SOURCE_FTP = "ftp"
        const val LIBRARY_SOURCE_SFTP = "sftp"

        fun normalizeLibrarySource(source: String): String = when {
            source == LIBRARY_SOURCE_NETEASE -> LIBRARY_SOURCE_NETEASE
            source == LIBRARY_SOURCE_NAVIDROME -> LIBRARY_SOURCE_NAVIDROME
            source == LIBRARY_SOURCE_OPENSUBSONIC -> LIBRARY_SOURCE_OPENSUBSONIC
            source == LIBRARY_SOURCE_EMBY -> LIBRARY_SOURCE_EMBY
            source == LIBRARY_SOURCE_WEBDAV -> LIBRARY_SOURCE_WEBDAV
            source == LIBRARY_SOURCE_SMB -> LIBRARY_SOURCE_SMB
            source == LIBRARY_SOURCE_FTP -> LIBRARY_SOURCE_FTP
            source == LIBRARY_SOURCE_SFTP -> LIBRARY_SOURCE_SFTP
            com.ella.music.data.sourceplugin.isSourcePluginKey(source) -> source
            else -> LIBRARY_SOURCE_LOCAL
        }

        const val APP_LANGUAGE_ZH_CN = "zh-CN"
        const val APP_LANGUAGE_ZH_TW = "zh-TW"
        const val APP_LANGUAGE_EN = "en"
        const val APP_LANGUAGE_JA = "ja"
        const val APP_LANGUAGE_KO = "ko"
        const val APP_LANGUAGE_DE = "de"
        const val APP_LANGUAGE_FR = "fr"
        const val APP_LANGUAGE_RU = "ru"
        const val APP_LANGUAGE_TR = "tr"
        const val APP_LANGUAGE_AR = "ar"
        const val DEFAULT_RECENTS_ICON_FOLLOWS_SYSTEM_THEME = true
        const val APP_ICON_STYLE_DEFAULT = "default"
        const val APP_ICON_STYLE_ANIME = "anime"
        const val APP_ICON_STYLE_LOLI = "loli"
        const val APP_ICON_STYLE_TRADITIONAL = "traditional"
        const val BOTTOM_DOCK_ITEM_HOME = "home"
        const val BOTTOM_DOCK_ITEM_LIBRARY = "library"
        const val BOTTOM_DOCK_ITEM_SEARCH = "search"
        const val BOTTOM_DOCK_ITEM_PLAYLISTS = "playlists"
        const val BOTTOM_DOCK_ITEM_FOLDER = "folder"
        const val BOTTOM_DOCK_ITEM_FOLDER_TREE = "folder_tree"
        const val BOTTOM_DOCK_ITEM_FOLDER_PLAYLISTS = "folder_playlist"
        const val BOTTOM_DOCK_ITEM_ARTIST = "artist"
        const val BOTTOM_DOCK_ITEM_ALBUM = "album"
        const val BOTTOM_DOCK_ITEM_SCAN_SETTINGS = "scan_settings"
        const val BOTTOM_DOCK_ITEM_SETTINGS = "settings"
        const val BOTTOM_DOCK_ITEM_YEAR = "year"
        const val BOTTOM_DOCK_ITEM_GENRE = "genre"
        const val BOTTOM_DOCK_ITEM_COMPOSER = "composer"
        const val BOTTOM_DOCK_ITEM_ARRANGER = "arranger"
        const val BOTTOM_DOCK_ITEM_LYRICIST = "lyricist"
        const val BOTTOM_DOCK_ITEM_PRODUCER = "producer"
        const val BOTTOM_DOCK_ITEM_ANALYTICS = "analytics"
        const val BOTTOM_DOCK_ITEM_LIBRARY_ANALYSIS = "library_analysis"
        const val MAX_BOTTOM_DOCK_ITEMS = 4
        const val MAX_BOTTOM_DOCK_ITEMS_WITH_SEARCH = 5
        const val DEFAULT_BOTTOM_DOCK_ITEMS = "$BOTTOM_DOCK_ITEM_HOME,$BOTTOM_DOCK_ITEM_LIBRARY,$BOTTOM_DOCK_ITEM_SETTINGS,$BOTTOM_DOCK_ITEM_PLAYLISTS,$BOTTOM_DOCK_ITEM_SEARCH"
        const val DEFAULT_BOTTOM_DOCK_STARTUP_ITEM = BOTTOM_DOCK_ITEM_HOME
        const val BOTTOM_BAR_CORNER_RADIUS_MIN_DP = 0
        const val BOTTOM_BAR_CORNER_RADIUS_MAX_DP = 32
        const val DEFAULT_BOTTOM_BAR_CORNER_RADIUS_DP = 32
        const val BOTTOM_BAR_LIQUID_BLUR_RADIUS_MIN_DP = 0
        const val BOTTOM_BAR_LIQUID_BLUR_RADIUS_MAX_DP = 24
        const val DEFAULT_BOTTOM_BAR_LIQUID_BLUR_RADIUS_DP = 6
        const val BOTTOM_BAR_LIQUID_REFRACTION_MIN_DP = 0
        const val BOTTOM_BAR_LIQUID_REFRACTION_MAX_DP = 48
        const val DEFAULT_BOTTOM_BAR_LIQUID_REFRACTION_HEIGHT_DP = 24
        const val DEFAULT_BOTTOM_BAR_LIQUID_REFRACTION_AMOUNT_DP = 24
        const val BOTTOM_BAR_LIQUID_CHROMATIC_ABERRATION_MIN_PERCENT = 0
        const val BOTTOM_BAR_LIQUID_CHROMATIC_ABERRATION_MAX_PERCENT = 100
        const val DEFAULT_BOTTOM_BAR_LIQUID_CHROMATIC_ABERRATION_PERCENT = 0
        const val DESKTOP_LYRIC_STATUS_POSITION_LEFT = 0
        const val DESKTOP_LYRIC_STATUS_POSITION_CENTER = 1
        const val DESKTOP_LYRIC_STATUS_POSITION_RIGHT = 2
        const val DESKTOP_LYRIC_STATUS_ALIGN_LEFT = 0
        const val DESKTOP_LYRIC_STATUS_ALIGN_CENTER = 1
        const val DESKTOP_LYRIC_STATUS_ALIGN_RIGHT = 2
        const val PLAYER_LYRIC_ALIGN_LEFT = 0
        const val PLAYER_LYRIC_ALIGN_CENTER = 1
        const val PLAYER_LYRIC_ALIGN_RIGHT = 2
        // #781: which part of the current row-block lands on the lyric focus anchor.
        const val PLAYER_LYRIC_BLOCK_ALIGN_TOP = 0
        const val PLAYER_LYRIC_BLOCK_ALIGN_CENTER = 1
        const val PLAYER_LYRIC_BLOCK_ALIGN_BOTTOM = 2
        const val PLAYER_LYRIC_BLOCK_ALIGN_MAIN = 3
        const val PLAYER_LYRIC_FOCUS_POSITION_MAX = 10_000
        const val DEFAULT_PLAYER_LYRIC_FOCUS_POSITION = 2_400
        const val PLAYER_LYRIC_OPACITY_TENTHS_MAX = 1_000
        const val DEFAULT_PLAYER_LYRIC_UNSUNG_OPACITY = 1_000
        const val DEFAULT_PLAYER_LYRIC_DIMMED_OPACITY = 240
        const val PLAYER_MINI_LYRIC_VERTICAL_ALIGN_TOP = 0
        const val PLAYER_MINI_LYRIC_VERTICAL_ALIGN_CENTER = 1
        const val DESKTOP_LYRIC_STATUS_VERTICAL_TOP = 0
        const val DESKTOP_LYRIC_STATUS_VERTICAL_CENTER = 1
        const val DESKTOP_LYRIC_STATUS_VERTICAL_BOTTOM = 2
        const val DESKTOP_LYRIC_LINE_POSITION_TOP = 0
        const val DESKTOP_LYRIC_LINE_POSITION_CENTER = 1
        const val DESKTOP_LYRIC_LINE_POSITION_BOTTOM = 2
        /** Floating-lyric mode only: anchor the main lyric row's center on the window center. */
        const val DESKTOP_LYRIC_LINE_POSITION_MAIN = 3
        const val DESKTOP_LYRIC_STATUS_SECONDARY_OFF = 0
        const val DESKTOP_LYRIC_STATUS_SECONDARY_TRANSLATION = 1
        const val DESKTOP_LYRIC_STATUS_SECONDARY_PRONUNCIATION = 2
        const val LYRIC_SECONDARY_OFF = 0
        const val LYRIC_SECONDARY_TRANSLATION = 1
        const val LYRIC_SECONDARY_PRONUNCIATION = 2
        const val MINI_PLAYER_RIGHT_NEXT = 0
        const val MINI_PLAYER_RIGHT_QUEUE = 1
        const val STARTUP_POSTER_DURATION_MIN_MS = 100
        const val STARTUP_POSTER_DURATION_MAX_MS = 3_000
        // Keep startup responsive while still allowing the poster to be noticed.
        const val DEFAULT_STARTUP_POSTER_DURATION_MS = 1_000
        const val SONG_RATING_DISPLAY_STAR_NUMBER = 0
        const val SONG_RATING_DISPLAY_STARS = 1
        const val LIBRARY_LAYOUT_LIST = 0
        const val LIBRARY_LAYOUT_MULTI_ROW = 1
        const val LIBRARY_LAYOUT_GRID = 2
        const val LIBRARY_LAYOUT_DETAILS = 3
        const val MEDIA_NOTIFICATION_BUTTON_PLAYBACK_MODE = "playback_mode"
        const val MEDIA_NOTIFICATION_BUTTON_DESKTOP_LYRIC = "desktop_lyric"
        const val MEDIA_NOTIFICATION_BUTTON_FAVORITE = "favorite"
        const val MEDIA_NOTIFICATION_BUTTON_CLOSE = "close"
        val DEFAULT_MEDIA_NOTIFICATION_BUTTON_IDS = listOf(
            MEDIA_NOTIFICATION_BUTTON_FAVORITE,
            MEDIA_NOTIFICATION_BUTTON_PLAYBACK_MODE
        )
        val MEDIA_NOTIFICATION_BUTTON_IDS = listOf(
            MEDIA_NOTIFICATION_BUTTON_PLAYBACK_MODE,
            MEDIA_NOTIFICATION_BUTTON_DESKTOP_LYRIC,
            MEDIA_NOTIFICATION_BUTTON_FAVORITE,
            MEDIA_NOTIFICATION_BUTTON_CLOSE
        )

        fun normalizeMediaNotificationButtonIds(value: String): List<String> {
            val selected = value.removePrefix("v2:")
                .split(',', '，', ';', '；', '\n')
                .asSequence()
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in MEDIA_NOTIFICATION_BUTTON_IDS }
                .distinct()
                .take(2)
                .toList()
            val pair = (selected + DEFAULT_MEDIA_NOTIFICATION_BUTTON_IDS).distinct().take(2)
            // Old preferences stored unordered pairs. Preserve the actual notification order.
            return if (value.startsWith("v2:")) pair else pair.sortedBy {
                when (it) {
                    MEDIA_NOTIFICATION_BUTTON_DESKTOP_LYRIC -> 0
                    MEDIA_NOTIFICATION_BUTTON_FAVORITE -> 1
                    else -> 2
                }
            }
        }

        fun updateMediaNotificationButton(value: String, slot: Int, id: String): String {
            require(slot in 0..1 && id in MEDIA_NOTIFICATION_BUTTON_IDS)
            val pair = normalizeMediaNotificationButtonIds(value).toMutableList()
            if (pair[1 - slot] == id) pair[1 - slot] = pair[slot]
            pair[slot] = id
            return pair.joinToString(",", prefix = "v2:")
        }
        val SEARCH_ALL_CATEGORY_TYPES = setOf("folder", "folder_playlist", "composer", "arranger", "lyricist", "producer", "genre", "year")
        val SEARCH_ALL_SONG_MATCH_TYPES = linkedSetOf(
            "title", "artist", "album", "file_name", "translated_name", "alias", "comment", "tag",
            "lyricist", "composer", "arranger", "producer", "album_artist", "genre", "year", "lyrics"
        )

        const val DEFAULT_OPENAI_BASE_URL = "https://api.deepseek.com/v1"
        const val DEFAULT_OPENAI_MODEL = "deepseek-flash"
        const val AI_API_PROTOCOL_COMPATIBLE = 0
        const val AI_API_PROTOCOL_ANTHROPIC = 1
        const val LIST_QUALITY_DISPLAY_TABLET = 0
        const val LIST_QUALITY_DISPLAY_PHONE = 1
        const val LIST_QUALITY_DISPLAY_ALWAYS = 2

        fun shouldShowListQuality(mode: Int, smallestScreenWidthDp: Int): Boolean =
            when (mode.coerceIn(LIST_QUALITY_DISPLAY_TABLET, LIST_QUALITY_DISPLAY_ALWAYS)) {
                LIST_QUALITY_DISPLAY_PHONE -> smallestScreenWidthDp < 600
                LIST_QUALITY_DISPLAY_ALWAYS -> true
                else -> smallestScreenWidthDp >= 600
            }

        const val DEFAULT_SHORTCUT_LIBRARY_LABEL = "音乐库"
        const val DEFAULT_SHORTCUT_PLAYLISTS_LABEL = "歌单"
        const val DEFAULT_SHORTCUT_FOLDER_LABEL = "文件夹"

        // Android 7.1+ dynamic shortcuts. Keep the identifiers independent from the screen
        // routes so an existing launcher shortcut does not change identity when a route evolves.
        const val APP_SHORTCUT_LIBRARY = "library"
        const val APP_SHORTCUT_SEARCH = "search"
        const val APP_SHORTCUT_PLAY = "play"
        const val APP_SHORTCUT_SHUFFLE_ALL = "shuffle_all"
        const val APP_SHORTCUT_PLAYLISTS = "playlists"
        const val APP_SHORTCUT_FOLDERS = "folders"
        const val APP_SHORTCUT_FOLDER_TREE = "folder_tree"
        const val APP_SHORTCUT_FOLDER_PLAYLISTS = "folder_playlists"
        const val APP_SHORTCUT_ALBUMS = "albums"
        const val APP_SHORTCUT_ARTISTS = "artists"
        const val APP_SHORTCUT_GENRES = "genres"
        const val APP_SHORTCUT_YEARS = "years"
        const val APP_SHORTCUT_COMPOSERS = "composers"
        const val APP_SHORTCUT_ARRANGERS = "arrangers"
        const val APP_SHORTCUT_LYRICISTS = "lyricists"
        const val APP_SHORTCUT_PRODUCERS = "producers"
        const val APP_SHORTCUT_ANALYTICS = "analytics"
        const val APP_SHORTCUT_LIBRARY_ANALYSIS = "library_analysis"
        const val APP_SHORTCUT_SCAN_SETTINGS = "scan_settings"
        const val APP_SHORTCUT_SETTINGS = "settings"
        const val MAX_APP_SHORTCUTS = 5
        val APP_SHORTCUT_IDS = listOf(
            APP_SHORTCUT_LIBRARY,
            APP_SHORTCUT_SEARCH,
            APP_SHORTCUT_PLAY,
            APP_SHORTCUT_SHUFFLE_ALL,
            APP_SHORTCUT_PLAYLISTS,
            APP_SHORTCUT_FOLDERS,
            APP_SHORTCUT_FOLDER_TREE,
            APP_SHORTCUT_FOLDER_PLAYLISTS,
            APP_SHORTCUT_ALBUMS,
            APP_SHORTCUT_ARTISTS,
            APP_SHORTCUT_GENRES,
            APP_SHORTCUT_YEARS,
            APP_SHORTCUT_COMPOSERS,
            APP_SHORTCUT_ARRANGERS,
            APP_SHORTCUT_LYRICISTS,
            APP_SHORTCUT_PRODUCERS,
            APP_SHORTCUT_ANALYTICS,
            APP_SHORTCUT_LIBRARY_ANALYSIS,
            APP_SHORTCUT_SCAN_SETTINGS,
            APP_SHORTCUT_SETTINGS
        )
        val DEFAULT_APP_SHORTCUT_ORDER = listOf(
            APP_SHORTCUT_LIBRARY,
            APP_SHORTCUT_SEARCH,
            APP_SHORTCUT_PLAY,
            APP_SHORTCUT_SHUFFLE_ALL
        )

        @StringRes
        val DEFAULT_SHORTCUT_LIBRARY_LABEL_RES = R.string.settings_shortcut_library
        @StringRes
        val DEFAULT_SHORTCUT_PLAYLISTS_LABEL_RES = R.string.settings_shortcut_playlists
        @StringRes
        val DEFAULT_SHORTCUT_FOLDER_LABEL_RES = R.string.settings_shortcut_folder

        const val DEFAULT_HOME_SECTION_ORDER = "library,online,recent"
        const val DEFAULT_HOME_TOP_BAR_ACTION_ORDER = "shuffle,analytics,ai,settings"
        const val DEFAULT_RANDOM_SORT_SEED = 0
        const val HOME_RECENT_SECTION_MODE_PLAYED = 0
        const val HOME_RECENT_SECTION_MODE_ADDED = 1
        const val DEFAULT_HOME_LIBRARY_TILE_ORDER = "artist,album,recent_playback,poster_wall,folder,folder_tree,folder_playlist,playlist,genre,year,composer,arranger,lyricist,producer"
        const val DEFAULT_HOME_ONLINE_TILE_ORDER = "lx,musicfree"
        const val LEGACY_DEFAULT_ARTIST_SEPARATORS = "/\nfeat.\n&\n,"
        const val DEFAULT_ARTIST_SEPARATORS = "/\nfeat.\n&\n,\n、"
        const val DEFAULT_GENRE_SEPARATORS = ";"
        // 专辑合并策略 (#752): the album name is always part of the identity.
        const val DEFAULT_ALBUM_MERGE_FIELDS = "ALBUM,ALBUMARTIST"

        val LYRIC_SOURCE_PRIORITY_IDS = listOf(
            LYRIC_SOURCE_EMBEDDED_TTML,
            LYRIC_SOURCE_EMBEDDED_PLAIN,
            LYRIC_SOURCE_EXTERNAL_TTML,
            LYRIC_SOURCE_EXTERNAL_PLAIN
        )
        val PLAYER_PROGRESS_INFO_IDS = listOf(
            PLAYER_PROGRESS_INFO_QUALITY,
            PLAYER_PROGRESS_INFO_AUDIO,
            PLAYER_PROGRESS_INFO_OUTPUT
        )
        val BOTTOM_DOCK_ITEM_IDS = listOf(
            BOTTOM_DOCK_ITEM_HOME,
            BOTTOM_DOCK_ITEM_LIBRARY,
            BOTTOM_DOCK_ITEM_SEARCH,
            BOTTOM_DOCK_ITEM_PLAYLISTS,
            BOTTOM_DOCK_ITEM_FOLDER,
            BOTTOM_DOCK_ITEM_FOLDER_TREE,
            BOTTOM_DOCK_ITEM_FOLDER_PLAYLISTS,
            BOTTOM_DOCK_ITEM_ARTIST,
            BOTTOM_DOCK_ITEM_ALBUM,
            BOTTOM_DOCK_ITEM_SCAN_SETTINGS,
            BOTTOM_DOCK_ITEM_SETTINGS,
            BOTTOM_DOCK_ITEM_YEAR,
            BOTTOM_DOCK_ITEM_GENRE,
            BOTTOM_DOCK_ITEM_COMPOSER,
            BOTTOM_DOCK_ITEM_ARRANGER,
            BOTTOM_DOCK_ITEM_LYRICIST,
            BOTTOM_DOCK_ITEM_PRODUCER,
            BOTTOM_DOCK_ITEM_ANALYTICS,
            BOTTOM_DOCK_ITEM_LIBRARY_ANALYSIS
        )

        fun normalizeLyricSourcePriority(value: String): String {
            val requested = value
                .split(',', '，', ';', '；')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in LYRIC_SOURCE_PRIORITY_IDS }
                .distinct()
            // An empty list means every source is disabled. Do not re-expand to the defaults.
            return requested.joinToString(",")
        }

        fun normalizePlayerProgressInfoPriority(value: String): String {
            val requested = value
                .split(',', '，', ';', '；')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in PLAYER_PROGRESS_INFO_IDS }
                .distinct()
            return requested.joinToString(",")
        }

        fun migratePlayerProgressInfoPriority(
            stored: String?,
            showQuality: Boolean?,
            showAudioInfo: Boolean?,
            showOutputDevice: Boolean?
        ): String {
            if (stored != null) return normalizePlayerProgressInfoPriority(stored)
            return listOfNotNull(
                PLAYER_PROGRESS_INFO_QUALITY.takeIf { showQuality != false },
                PLAYER_PROGRESS_INFO_AUDIO.takeIf { showAudioInfo != false },
                PLAYER_PROGRESS_INFO_OUTPUT.takeIf { showOutputDevice != false }
            ).joinToString(",")
        }

        fun normalizeBottomDockItems(value: String): String {
            val requested = value
                .split(',', '，', ';', '；', '\n')
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in BOTTOM_DOCK_ITEM_IDS }
                .distinct()
                .take(MAX_BOTTOM_DOCK_ITEMS_WITH_SEARCH)
            return requested
                .ifEmpty { DEFAULT_BOTTOM_DOCK_ITEMS.split(',') }
                .joinToString(",")
        }

        fun maxBottomDockItems(mergeSearch: Boolean): Int =
            if (mergeSearch) MAX_BOTTOM_DOCK_ITEMS_WITH_SEARCH else MAX_BOTTOM_DOCK_ITEMS

        fun visibleBottomDockItems(items: List<String>, mergeSearch: Boolean): List<String> {
            val base = items.filter { mergeSearch || it != BOTTOM_DOCK_ITEM_SEARCH }
            return base.take(maxBottomDockItems(mergeSearch))
        }

        /**
         * Keeps the launch destination tied to an entry that is actually present in the dock.
         * Home remains the default whenever it is configured; if a user deliberately removes Home,
         * the first configured entry is the safest replacement.
         */
        fun normalizeBottomDockStartupItem(
            value: String?,
            configuredItems: List<String>
        ): String {
            val configured = configuredItems
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in BOTTOM_DOCK_ITEM_IDS }
                .distinct()
            val requested = value?.trim()?.lowercase(Locale.ROOT)
            return requested
                ?.takeIf { it in configured }
                ?: DEFAULT_BOTTOM_DOCK_STARTUP_ITEM.takeIf { it in configured }
                ?: configured.firstOrNull()
                ?: DEFAULT_BOTTOM_DOCK_STARTUP_ITEM
        }

        fun normalizeAppShortcutOrder(value: String): List<String> =
            value
                .split(',', '，', ';', '；', '\n')
                .asSequence()
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it in APP_SHORTCUT_IDS }
                .distinct()
                .take(MAX_APP_SHORTCUTS)
                .toList()
    }

    private val desktopLyricSettings = DesktopLyricSettings(context.dataStore)

    val desktopLyricEnabled get() = desktopLyricSettings.desktopLyricEnabled
    val desktopLyricHideWhenPaused get() = desktopLyricSettings.desktopLyricHideWhenPaused
    val desktopLyricHideInLandscape get() = desktopLyricSettings.desktopLyricHideInLandscape
    val desktopLyricHideOnPlayerPage get() = desktopLyricSettings.desktopLyricHideOnPlayerPage
    val desktopLyricHideOnLyricsPage get() = desktopLyricSettings.desktopLyricHideOnLyricsPage
    val desktopLyricStatusBarMode get() = desktopLyricSettings.desktopLyricStatusBarMode
    val desktopLyricStatusBarHideWhenPaused get() = desktopLyricSettings.desktopLyricStatusBarHideWhenPaused
    val desktopLyricStatusBarHideInLandscape get() = desktopLyricSettings.desktopLyricStatusBarHideInLandscape
    val desktopLyricWidth get() = desktopLyricSettings.desktopLyricWidth
    val desktopLyricStatusBarTopOffset get() = desktopLyricSettings.desktopLyricStatusBarTopOffset
    val desktopLyricStatusBarPosition get() = desktopLyricSettings.desktopLyricStatusBarPosition
    val desktopLyricStatusBarWidth get() = desktopLyricSettings.desktopLyricStatusBarWidth
    val desktopLyricStatusBarXOffset get() = desktopLyricSettings.desktopLyricStatusBarXOffset
    val desktopLyricStatusBarTextAlign get() = desktopLyricSettings.desktopLyricStatusBarTextAlign
    val desktopLyricStatusBarVerticalAlign get() = desktopLyricSettings.desktopLyricStatusBarVerticalAlign
    val desktopLyricStatusBarSecondary get() = desktopLyricSettings.desktopLyricStatusBarSecondary
    val desktopLyricStatusBarSecondaryOpacity get() = desktopLyricSettings.desktopLyricStatusBarSecondaryOpacity
    val desktopLyricStatusBarMergeSecondary get() = desktopLyricSettings.desktopLyricStatusBarMergeSecondary
    val desktopLyricStatusBarFontScale get() = desktopLyricSettings.desktopLyricStatusBarFontScale
    val desktopLyricStatusBarTranslationScale get() = desktopLyricSettings.desktopLyricStatusBarTranslationScale
    val desktopLyricStatusBarOpacity get() = desktopLyricSettings.desktopLyricStatusBarOpacity
    val desktopLyricStatusBarTextColor get() = desktopLyricSettings.desktopLyricStatusBarTextColor
    val desktopLyricLocked get() = desktopLyricSettings.desktopLyricLocked
    val desktopLyricFontScale get() = desktopLyricSettings.desktopLyricFontScale
    val desktopLyricTranslationScale get() = desktopLyricSettings.desktopLyricTranslationScale
    val desktopLyricOpacity get() = desktopLyricSettings.desktopLyricOpacity
    val desktopLyricTextColor get() = desktopLyricSettings.desktopLyricTextColor
    val desktopLyricGlowEnabled get() = desktopLyricSettings.desktopLyricGlowEnabled
    val desktopLyricWordLift get() = desktopLyricSettings.desktopLyricWordLift
    /** #815.4: 「逐行歌词逐字化」 for the floating desktop lyric overlay. */
    val desktopLyricFauxWordTiming get() = desktopLyricSettings.desktopLyricFauxWordTiming
    /** #815 ⑥-③: floating desktop lyric visual style (classic / 凝彩 / 绘光 / 商籁). */
    val desktopLyricStyle get() = desktopLyricSettings.desktopLyricStyle
    suspend fun setDesktopLyricStyle(style: Int) = desktopLyricSettings.setDesktopLyricStyle(style)
    internal fun transferLibraryConfig(source: String): Flow<com.ella.music.data.ftp.TransferLibraryConfig> {
        require(source in setOf(LIBRARY_SOURCE_FTP, LIBRARY_SOURCE_SFTP))
        val key = if (source == LIBRARY_SOURCE_SFTP) KEY_SFTP_CONFIG else KEY_FTP_CONFIG
        return context.dataStore.data.map { com.ella.music.data.ftp.TransferLibraryConfig.parse(it[key].orEmpty()) }
    }
    internal suspend fun setTransferLibraryConfig(source: String, config: com.ella.music.data.ftp.TransferLibraryConfig) {
        require(source in setOf(LIBRARY_SOURCE_FTP, LIBRARY_SOURCE_SFTP))
        val location = com.ella.music.data.ftp.TransferLocation.parse(config.url)
        require((source == LIBRARY_SOURCE_SFTP) == (location.scheme == "sftp"))
        val key = if (source == LIBRARY_SOURCE_SFTP) KEY_SFTP_CONFIG else KEY_FTP_CONFIG
        context.dataStore.edit { it[key] = config.copy(url = location.url()).json() }
    }
    val metadataEditorKeepModifiedTime: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_METADATA_EDITOR_KEEP_MODIFIED_TIME] ?: false }
    suspend fun setMetadataEditorKeepModifiedTime(value: Boolean) {
        context.dataStore.edit { it[KEY_METADATA_EDITOR_KEEP_MODIFIED_TIME] = value }
    }
    val neteaseKeyEditorKeepModifiedTime: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_NETEASE_KEY_EDITOR_KEEP_MODIFIED_TIME] ?: false }
    suspend fun setNeteaseKeyEditorKeepModifiedTime(value: Boolean) {
        context.dataStore.edit { it[KEY_NETEASE_KEY_EDITOR_KEEP_MODIFIED_TIME] = value }
    }
    val smbUrl: Flow<String> = context.dataStore.data.map { it[KEY_SMB_URL] ?: "" }
    val smbProtocol: Flow<String> = context.dataStore.data.map { it[KEY_SMB_PROTOCOL] ?: "auto" }
    suspend fun setSmbProtocol(value: String) { context.dataStore.edit { it[KEY_SMB_PROTOCOL] = value } }
    val smbUsername: Flow<String> = context.dataStore.data.map { it[KEY_SMB_USERNAME] ?: "" }
    val smbDomain: Flow<String> = context.dataStore.data.map { it[KEY_SMB_DOMAIN] ?: "" }
    suspend fun setSmbConfig(url: String, username: String, domain: String) { context.dataStore.edit {
        it[KEY_SMB_URL] = url.trim(); it[KEY_SMB_USERNAME] = username.trim(); it[KEY_SMB_DOMAIN] = domain.trim()
    } }
    val artistImageSaveLocation: Flow<String> = context.dataStore.data.map { it[KEY_ARTIST_IMAGE_SAVE_LOCATION] ?: "default" }
    val musicVideoDownloadLocation: Flow<String> = context.dataStore.data.map { it[KEY_MV_DOWNLOAD_LOCATION] ?: "default" }
    val musicVideoDownloadTemplate: Flow<String> = context.dataStore.data.map { it[KEY_MV_DOWNLOAD_TEMPLATE] ?: "{artist} - {title}" }
    val posterWallSource: Flow<String> = context.dataStore.data.map { it[KEY_POSTER_WALL_SOURCE].orEmpty() }
    suspend fun setPosterWallSource(source: String) {
        require(source == "queue" || source == "library")
        context.dataStore.edit { it[KEY_POSTER_WALL_SOURCE] = source }
    }
    val posterWallStackLayouts: Flow<String> = context.dataStore.data.map { it[KEY_POSTER_WALL_STACK_LAYOUTS] ?: "{}" }
    suspend fun setPosterWallStackLayout(scope: String, groups: String) {
        context.dataStore.edit { prefs ->
            val layouts = runCatching { org.json.JSONObject(prefs[KEY_POSTER_WALL_STACK_LAYOUTS] ?: "{}") }
                .getOrElse { org.json.JSONObject() }
            layouts.put(scope, org.json.JSONArray(groups))
            prefs[KEY_POSTER_WALL_STACK_LAYOUTS] = layouts.toString()
        }
    }
    val posterWallStacked: Flow<Boolean> = context.dataStore.data.map { it[KEY_POSTER_WALL_STACKED] ?: false }
    suspend fun setArtistImageSaveLocation(value: String) { context.dataStore.edit { it[KEY_ARTIST_IMAGE_SAVE_LOCATION] = value.trim() } }
    suspend fun setMusicVideoDownloadLocation(value: String) { context.dataStore.edit { it[KEY_MV_DOWNLOAD_LOCATION] = value.trim() } }
    suspend fun setMusicVideoDownloadTemplate(value: String) { context.dataStore.edit { it[KEY_MV_DOWNLOAD_TEMPLATE] = value } }
    val songDownloadLocation: Flow<String> = context.dataStore.data.map { it[KEY_SONG_DOWNLOAD_LOCATION] ?: "default" }
    suspend fun setSongDownloadLocation(value: String) { context.dataStore.edit { it[KEY_SONG_DOWNLOAD_LOCATION] = value.trim() } }
    suspend fun setPosterWallStacked(enabled: Boolean) { context.dataStore.edit { it[KEY_POSTER_WALL_STACKED] = enabled } }
    val spotifyCanvasEnabled: Flow<Boolean> = context.dataStore.data.map { it[KEY_SPOTIFY_CANVAS_ENABLED] ?: false }
    suspend fun setSpotifyCanvasEnabled(enabled: Boolean) { context.dataStore.edit { it[KEY_SPOTIFY_CANVAS_ENABLED] = enabled } }
    val spotifyCanvasAutoHideControls: Flow<Boolean> = context.dataStore.data.map { it[KEY_SPOTIFY_CANVAS_AUTO_HIDE] ?: false }
    suspend fun setSpotifyCanvasAutoHideControls(enabled: Boolean) { context.dataStore.edit { it[KEY_SPOTIFY_CANVAS_AUTO_HIDE] = enabled } }
    suspend fun setDesktopLyricWordLift(enabled: Boolean) = desktopLyricSettings.setDesktopLyricWordLift(enabled)
    val desktopLyricOutlineEnabled get() = desktopLyricSettings.desktopLyricOutlineEnabled
    val desktopLyricOutlineColor get() = desktopLyricSettings.desktopLyricOutlineColor
    val desktopLyricBackgroundMode get() = desktopLyricSettings.desktopLyricBackgroundMode
    val desktopLyricBackgroundOpacity get() = desktopLyricSettings.desktopLyricBackgroundOpacity
    val desktopLyricSyncCoverContentColor get() = desktopLyricSettings.desktopLyricSyncCoverContentColor
    val desktopLyricGlowRadiusTenths get() = desktopLyricSettings.desktopLyricGlowRadiusTenths
    val desktopLyricCurrentLinePosition get() = desktopLyricSettings.desktopLyricCurrentLinePosition
    val desktopLyricUnsungOpacityTenths get() = desktopLyricSettings.desktopLyricUnsungOpacityTenths
    val desktopLyricX get() = desktopLyricSettings.desktopLyricX
    val desktopLyricY get() = desktopLyricSettings.desktopLyricY

    suspend fun setDesktopLyricEnabled(enabled: Boolean) = desktopLyricSettings.setDesktopLyricEnabled(enabled)
    suspend fun setDesktopLyricHideWhenPaused(enabled: Boolean) = desktopLyricSettings.setDesktopLyricHideWhenPaused(enabled)
    suspend fun setDesktopLyricHideInLandscape(enabled: Boolean) = desktopLyricSettings.setDesktopLyricHideInLandscape(enabled)
    suspend fun setDesktopLyricHideOnPlayerPage(enabled: Boolean) = desktopLyricSettings.setDesktopLyricHideOnPlayerPage(enabled)
    suspend fun setDesktopLyricHideOnLyricsPage(enabled: Boolean) = desktopLyricSettings.setDesktopLyricHideOnLyricsPage(enabled)
    suspend fun setDesktopLyricStatusBarMode(enabled: Boolean) = desktopLyricSettings.setDesktopLyricStatusBarMode(enabled)
    suspend fun setDesktopLyricStatusBarHideWhenPaused(enabled: Boolean) = desktopLyricSettings.setDesktopLyricStatusBarHideWhenPaused(enabled)
    suspend fun setDesktopLyricStatusBarHideInLandscape(enabled: Boolean) = desktopLyricSettings.setDesktopLyricStatusBarHideInLandscape(enabled)
    suspend fun setDesktopLyricWidth(widthPercent: Int) = desktopLyricSettings.setDesktopLyricWidth(widthPercent)
    suspend fun setDesktopLyricStatusBarTopOffset(offsetDp: Int) = desktopLyricSettings.setDesktopLyricStatusBarTopOffset(offsetDp)
    suspend fun setDesktopLyricStatusBarPosition(position: Int) = desktopLyricSettings.setDesktopLyricStatusBarPosition(position)
    suspend fun setDesktopLyricStatusBarWidth(widthPercent: Int) = desktopLyricSettings.setDesktopLyricStatusBarWidth(widthPercent)
    suspend fun setDesktopLyricStatusBarXOffset(offsetDp: Int) = desktopLyricSettings.setDesktopLyricStatusBarXOffset(offsetDp)
    suspend fun setDesktopLyricStatusBarTextAlign(align: Int) = desktopLyricSettings.setDesktopLyricStatusBarTextAlign(align)
    suspend fun setDesktopLyricStatusBarVerticalAlign(align: Int) = desktopLyricSettings.setDesktopLyricStatusBarVerticalAlign(align)
    suspend fun setDesktopLyricStatusBarSecondary(mode: Int) = desktopLyricSettings.setDesktopLyricStatusBarSecondary(mode)
    suspend fun setDesktopLyricStatusBarSecondaryOpacity(opacity: Int) = desktopLyricSettings.setDesktopLyricStatusBarSecondaryOpacity(opacity)
    suspend fun setDesktopLyricStatusBarMergeSecondary(enabled: Boolean) = desktopLyricSettings.setDesktopLyricStatusBarMergeSecondary(enabled)
    suspend fun setDesktopLyricStatusBarFontScale(scale: Int) = desktopLyricSettings.setDesktopLyricStatusBarFontScale(scale)
    suspend fun setDesktopLyricStatusBarTranslationScale(scale: Int) = desktopLyricSettings.setDesktopLyricStatusBarTranslationScale(scale)
    suspend fun setDesktopLyricStatusBarOpacity(opacity: Int) = desktopLyricSettings.setDesktopLyricStatusBarOpacity(opacity)
    suspend fun setDesktopLyricStatusBarTextColor(color: Int) = desktopLyricSettings.setDesktopLyricStatusBarTextColor(color)
    suspend fun setDesktopLyricLocked(locked: Boolean) = desktopLyricSettings.setDesktopLyricLocked(locked)
    suspend fun setDesktopLyricFontScale(scale: Int) = desktopLyricSettings.setDesktopLyricFontScale(scale)
    suspend fun setDesktopLyricTranslationScale(scale: Int) = desktopLyricSettings.setDesktopLyricTranslationScale(scale)
    suspend fun setDesktopLyricOpacity(opacity: Int) = desktopLyricSettings.setDesktopLyricOpacity(opacity)
    suspend fun setDesktopLyricTextColor(color: Int) = desktopLyricSettings.setDesktopLyricTextColor(color)
    suspend fun setDesktopLyricGlowEnabled(enabled: Boolean) = desktopLyricSettings.setDesktopLyricGlowEnabled(enabled)
    suspend fun setDesktopLyricOutlineEnabled(enabled: Boolean) = desktopLyricSettings.setDesktopLyricOutlineEnabled(enabled)
    suspend fun setDesktopLyricOutlineColor(color: Int) = desktopLyricSettings.setDesktopLyricOutlineColor(color)
    suspend fun setDesktopLyricBackgroundMode(mode: Int) = desktopLyricSettings.setDesktopLyricBackgroundMode(mode)
    suspend fun setDesktopLyricBackgroundOpacity(opacity: Int) = desktopLyricSettings.setDesktopLyricBackgroundOpacity(opacity)
    suspend fun setDesktopLyricSyncCoverContentColor(enabled: Boolean) =
        desktopLyricSettings.setDesktopLyricSyncCoverContentColor(enabled)
    suspend fun setDesktopLyricGlowRadiusTenths(tenths: Int) = desktopLyricSettings.setDesktopLyricGlowRadiusTenths(tenths)
    suspend fun setDesktopLyricCurrentLinePosition(position: Int) = desktopLyricSettings.setDesktopLyricCurrentLinePosition(position)
    suspend fun setDesktopLyricUnsungOpacityTenths(tenths: Int) = desktopLyricSettings.setDesktopLyricUnsungOpacityTenths(tenths)
    suspend fun setDesktopLyricFauxWordTiming(enabled: Boolean) = desktopLyricSettings.setDesktopLyricFauxWordTiming(enabled)
    suspend fun setDesktopLyricPosition(x: Int, y: Int) = desktopLyricSettings.setDesktopLyricPosition(x, y)
    suspend fun resetDesktopLyricPosition() = desktopLyricSettings.resetDesktopLyricPosition()

    /**
     * Exports settings for the legacy JSON format by default. Device-local artwork is only
     * included when the caller is building an archive that also carries the actual file.
     */
    val artistBiographyMatchRules: Flow<List<ArtistBiographyMatchRule>> = context.dataStore.data
        .map { decodeArtistBiographyMatchRules(it[KEY_ARTIST_BIO_MATCH_RULES].orEmpty()) }

    suspend fun setArtistBiographyMatchRules(rules: List<ArtistBiographyMatchRule>) {
        context.dataStore.edit { it[KEY_ARTIST_BIO_MATCH_RULES] = encodeArtistBiographyMatchRules(rules) }
    }

    val customMetadataCategories: Flow<List<CustomMetadataCategory>> = context.dataStore.data
        .map { decodeCustomCategories(it[KEY_CUSTOM_METADATA_CATEGORIES].orEmpty()) }

    val customFieldLabels: Flow<String> = context.dataStore.data
        .map { it[KEY_CUSTOM_FIELD_LABELS].orEmpty() }

    suspend fun setCustomFieldLabels(value: String) {
        context.dataStore.edit { prefs -> prefs[KEY_CUSTOM_FIELD_LABELS] = value.trim() }
    }

    suspend fun setCustomMetadataCategories(items: List<CustomMetadataCategory>) {
        val normalized = normalizeCustomCategories(items)
        val currentFeatures = homeFeatureItems.first()
        context.dataStore.edit { prefs ->
            val oldIds = decodeCustomCategories(prefs[KEY_CUSTOM_METADATA_CATEGORIES].orEmpty()).map { it.type }.toSet()
            val newIds = normalized.map { it.type }.toSet()
            val removed = oldIds - newIds
            val added = newIds - oldIds
            prefs[KEY_CUSTOM_METADATA_CATEGORIES] = encodeCustomCategories(normalized)
            fun updateCsv(key: Preferences.Key<String>, fallback: String, append: Collection<String> = emptyList()) {
                prefs[key] = ((prefs[key] ?: fallback).split(',').filter { it.isNotBlank() && it !in removed } + append).distinct().joinToString(",")
            }
            updateCsv(KEY_HOME_FEATURE_ITEMS, currentFeatures, added)
            updateCsv(KEY_HOME_LIBRARY_TILE_ORDER, DEFAULT_HOME_LIBRARY_TILE_ORDER, added)
            if (prefs[KEY_HOME_SHORTCUT_ITEMS] != null) updateCsv(KEY_HOME_SHORTCUT_ITEMS, "")
        }
    }

    suspend fun exportSettingsJson(includeDeviceLocalAssets: Boolean = false): JSONObject {
        val prefs = context.dataStore.data.first()
        val payload = JSONObject()
        prefs.asMap().forEach { (key, value) ->
            if (!includeDeviceLocalAssets && key.name == BACKUP_EXCLUDED_HOME_FEATURE_WALLPAPER_URI) {
                return@forEach
            }
            when (value) {
                is Boolean -> payload.put(key.name, value)
                is Int -> payload.put(key.name, value)
                is String -> payload.put(key.name, value)
            }
        }
        com.ella.music.data.netease.NeteaseLinks.exportBackup(context).let { links ->
            links.keys().forEach { key -> payload.put(key, links.opt(key)) }
        }
        AuxiliarySettingsBackup.export(context).let { auxiliary ->
            auxiliary.keys().forEach { key -> payload.put(key, auxiliary.opt(key)) }
        }
        return payload
    }

    /**
     * Restores a legacy JSON payload without touching the current device's home artwork. ZIP
     * archives pass [restoreDeviceLocalAssets] after materializing their artwork into this app's
     * private storage.
     */
    suspend fun restoreSettingsJson(
        payload: JSONObject,
        restoreDeviceLocalAssets: Boolean = false
    ) {
        val existingFeatures = homeFeatureItems.first()
        val restoredPreferences = context.dataStore.edit { prefs ->
            applySettingsRestore(prefs, payload, restoreDeviceLocalAssets, onKey = null)
            if (SettingsBackupValueType.STRING.accepts(payload.opt(KEY_CUSTOM_METADATA_CATEGORIES.name))) {
                val categories = decodeCustomCategories(prefs[KEY_CUSTOM_METADATA_CATEGORIES].orEmpty())
                prefs[KEY_CUSTOM_METADATA_CATEGORIES] = encodeCustomCategories(categories)
                val ids = categories.map { it.type }.toSet()
                fun repairCsv(key: Preferences.Key<String>, fallback: String, append: Boolean) {
                    if (payload.has(key.name)) return
                    prefs[key] = ((prefs[key] ?: fallback).split(',').filter { it.isNotBlank() &&
                        (!it.startsWith("tag_") || it in ids) } + if (append) ids else emptySet()).distinct().joinToString(",")
                }
                repairCsv(KEY_HOME_FEATURE_ITEMS, existingFeatures, true)
                repairCsv(KEY_HOME_LIBRARY_TILE_ORDER, DEFAULT_HOME_LIBRARY_TILE_ORDER, true)
                if (prefs[KEY_HOME_SHORTCUT_ITEMS] != null) repairCsv(KEY_HOME_SHORTCUT_ITEMS, "", false)
            }
        }
        refreshPinnedStateAfterRestore(restoredPreferences, payload.keys().asSequence().filter { it.startsWith("pinned_") }.toSet())
        com.ella.music.data.netease.NeteaseLinks.restoreBackup(context, payload)
        AuxiliarySettingsBackup.restore(context, payload)
    }

    /**
     * Every key [restoreSettingsJson] re-applies, with the value type it writes. Built by running
     * the same restore list against an empty payload, so it cannot drift from the restore code.
     * Used to compare a backup with the current app before restoring it.
     */
    //region Settings backup schema

    fun restorableSettingsSchema(): Map<String, SettingsBackupValueType> {
        val schema = linkedMapOf<String, SettingsBackupValueType>()
        applySettingsRestore(
            prefs = androidx.datastore.preferences.core.mutablePreferencesOf(),
            payload = JSONObject(),
            restoreDeviceLocalAssets = true
        ) { name, type -> schema[name] = type }
        schema.putAll(com.ella.music.data.netease.NeteaseLinks.backupSchema())
        schema.putAll(AuxiliarySettingsBackup.schema())
        return schema
    }

    private fun applySettingsRestore(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        payload: JSONObject,
        restoreDeviceLocalAssets: Boolean,
        onKey: ((String, SettingsBackupValueType) -> Unit)?
    ) {
        run<Unit> {
            fun setBoolean(key: Preferences.Key<Boolean>) {
                onKey?.invoke(key.name, SettingsBackupValueType.BOOLEAN)
                if (SettingsBackupValueType.BOOLEAN.accepts(payload.opt(key.name))) prefs[key] = payload.optBoolean(key.name)
            }
            fun setInt(key: Preferences.Key<Int>) {
                onKey?.invoke(key.name, SettingsBackupValueType.INT)
                if (SettingsBackupValueType.INT.accepts(payload.opt(key.name))) prefs[key] = payload.optInt(key.name)
            }
            fun setString(key: Preferences.Key<String>) {
                onKey?.invoke(key.name, SettingsBackupValueType.STRING)
                if (SettingsBackupValueType.STRING.accepts(payload.opt(key.name))) prefs[key] = payload.optString(key.name)
            }
            fun setFontPath(key: Preferences.Key<String>) {
                onKey?.invoke(key.name, SettingsBackupValueType.STRING)
                if (SettingsBackupValueType.STRING.accepts(payload.opt(key.name))) restoreFontPath(prefs, key, payload, restoreDeviceLocalAssets)
            }

            setBoolean(KEY_LYRICON_ENABLED)
            setBoolean(KEY_LYRICON_TRANSLATION)
            setBoolean(KEY_LYRICON_PRONUNCIATION)
            setBoolean(KEY_AUTO_SCAN)
            setBoolean(KEY_COLD_START_AUTO_SCAN)
            setBoolean(KEY_AUTO_SCAN_LOCAL_PLAYLISTS)
            setBoolean(KEY_FILTER_VIDEO_FILES)
            setBoolean(KEY_FOLDER_NAME_AS_ALBUM_WHEN_MISSING)
            setBoolean(KEY_GAPLESS)
            setBoolean(KEY_KARAOKE_ACCOMPANIMENT)
            setBoolean(KEY_SETUP_WIZARD_COMPLETED)
            setBoolean(KEY_CROSSFADE_ENABLED)
            setBoolean(KEY_CROSSFADE_KEEP_OUTRO)
            setInt(KEY_CROSSFADE_DURATION_MS)
            setInt(KEY_CROSSFADE_CURVE)
            setInt(KEY_PLAY_COUNT_THRESHOLD_PERCENT)
            setInt(KEY_PLAY_COUNT_THRESHOLD_DURATION_MS)
            setBoolean(KEY_TICKER_ENABLED)
            setBoolean(KEY_TICKER_HIDE_NOTIFICATION)
            setBoolean(KEY_TICKER_HEADS_UP_LYRICS)
            setBoolean(KEY_LIVE_UPDATE_LYRIC_ENABLED)
            setBoolean(KEY_XIAOMI_SUPER_ISLAND_LYRIC_ENABLED)
            setString(KEY_XIAOMI_SUPER_ISLAND_SETTINGS)
            setBoolean(KEY_VIVO_ATOM_WALKMAN_WHITELIST_ENABLED)
            setBoolean(KEY_VIVO_MEDIA_ISLAND_ENABLED)
            setBoolean(KEY_VIVO_MEDIA_ISLAND_ONLY)
            setBoolean(KEY_SAMSUNG_FLOATING_LYRIC_TRANSLATION)
            setBoolean(KEY_STATUS_BAR_ALLOW_PHONETIC)
            setBoolean(KEY_DESKTOP_LYRIC_ENABLED)
            setBoolean(KEY_DESKTOP_LYRIC_WORD_LIFT)
            setBoolean(KEY_DESKTOP_LYRIC_FAUX_WORD_TIMING)
            setBoolean(KEY_SPOTIFY_CANVAS_ENABLED)
            setBoolean(KEY_SPOTIFY_CANVAS_AUTO_HIDE)
            setString(KEY_ARTIST_IMAGE_SAVE_LOCATION)
            setString(KEY_SMB_URL)
            setString(KEY_SMB_USERNAME)
            setString(KEY_SMB_DOMAIN)
            setString(KEY_SMB_PROTOCOL)
            setString(KEY_MV_DOWNLOAD_LOCATION)
            setString(KEY_MV_DOWNLOAD_TEMPLATE)
            setString(KEY_SONG_DOWNLOAD_LOCATION)
            setBoolean(KEY_POSTER_WALL_STACKED)
            setString(KEY_POSTER_WALL_STACK_LAYOUTS)
            setString(KEY_POSTER_WALL_SOURCE)
            setBoolean(KEY_DESKTOP_LYRIC_HIDE_WHEN_PAUSED)
            setBoolean(KEY_DESKTOP_LYRIC_HIDE_IN_LANDSCAPE)
            setBoolean(KEY_DESKTOP_LYRIC_HIDE_ON_PLAYER_PAGE)
            setBoolean(KEY_DESKTOP_LYRIC_HIDE_ON_LYRICS_PAGE)
            setBoolean(KEY_DESKTOP_LYRIC_STATUS_BAR_MODE)
            setBoolean(KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_WHEN_PAUSED)
            setBoolean(KEY_DESKTOP_LYRIC_STATUS_BAR_HIDE_IN_LANDSCAPE)
            setBoolean(KEY_DESKTOP_LYRIC_STATUS_BAR_MERGE_SECONDARY)
            setBoolean(KEY_DESKTOP_LYRIC_LOCKED)
            setBoolean(KEY_DESKTOP_LYRIC_GLOW_ENABLED)
            setBoolean(KEY_DESKTOP_LYRIC_OUTLINE_ENABLED)
            setInt(DesktopLyricSettings.KEY_DESKTOP_LYRIC_OUTLINE_COLOR)
            setBoolean(KEY_DESKTOP_LYRIC_SYNC_COVER_CONTENT_COLOR)
            setBoolean(KEY_SUPER_LYRIC_ENABLED)
            setBoolean(KEY_SUPER_LYRIC_TRANSLATION)
            setBoolean(KEY_SUPER_LYRIC_PRONUNCIATION)
            setBoolean(KEY_LYRIC_GETTER_ENABLED)
            setBoolean(KEY_IGNORE_LYRIC_HEADER_TAGS)
            setBoolean(KEY_HIDE_LYRIC_EXTRA_INFO)
            setBoolean(KEY_REPLAYGAIN_ENABLED)
            setInt(KEY_REPLAYGAIN_MODE)
            setInt(KEY_REPLAYGAIN_PREAMP_HUNDREDTHS_DB)
            setBoolean(KEY_RESUME_PLAYBACK_POSITION)
            setBoolean(KEY_AUDIO_FOCUS_DISABLED)
            setBoolean(KEY_SHUFFLE_RESHUFFLE_ON_STARTUP)
            setBoolean(KEY_DISABLE_SEQUENTIAL_PLAYBACK)
            setBoolean(KEY_PLAYBACK_MODE_STOP_AFTER_CURRENT)
            setBoolean(KEY_LYRIC_PAGE_TRANSLATION)
            setBoolean(KEY_LYRIC_PAGE_KEEP_SCREEN_ON)
            setBoolean(KEY_APPLE_MUSIC_LYRICS_WORD_LIFT)
            setBoolean(KEY_LYRIC_RAINBOW_ENABLED)
            setBoolean(KEY_LYRIC_SUSTAIN_MOTION)
            setInt(KEY_LYRIC_LINE_END_HOLD_MS)
            setBoolean(KEY_LYRIC_HDR_HIGHLIGHT_ENABLED)
            setInt(KEY_LYRIC_HDR_BRIGHTNESS)
            setBoolean(KEY_PLAYER_PROGRESS_SHOW_QUALITY)
            setBoolean(KEY_PLAYER_PROGRESS_SHOW_AUDIO_INFO)
            setBoolean(KEY_PLAYER_PROGRESS_SHOW_OUTPUT_DEVICE)
            setString(KEY_PLAYER_PROGRESS_INFO_PRIORITY)
            setBoolean(KEY_PLAYER_PROGRESS_LONG_PRESS_CYCLE)
            setBoolean(KEY_PLAYER_PROGRESS_INFO_SEPARATED)
            setBoolean(KEY_PLAYLIST_SHOW_RATING_FILTER)
            setBoolean(KEY_PLAYLIST_SHOW_FAVORITE_FILTER)
            setBoolean(KEY_LIBRARY_SHOW_RATING_FILTER)
            setInt(KEY_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS)
            setInt(KEY_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE)
            setString(KEY_LYRIC_OPENING_TEMPLATE)
            setBoolean(KEY_LYRIC_OPENING_AS_FALLBACK)
            setBoolean(KEY_LYRIC_SHARE_LONG_PRESS_ENABLED)
            setBoolean(KEY_LYRIC_PRONUNCIATION_WORD_ALIGNED)
            setBoolean(KEY_LYRIC_PRONUNCIATION_BELOW)
            setBoolean(KEY_LYRIC_FONT_ITALIC)
            setBoolean(KEY_LYRIC_FONT_APPLY_TO_PAGE)
            setBoolean(KEY_LYRIC_FONT_APPLY_TO_DESKTOP)
            setBoolean(KEY_LYRIC_PERSPECTIVE_EFFECT)
            setBoolean(KEY_FULL_TAG_SEARCH_ENABLED)
            setBoolean(KEY_FULL_TAG_SEARCH_PROMPT_HANDLED)
            setBoolean(KEY_MINI_PLAYER_LYRIC_TRANSLATION)
            setBoolean(KEY_MINI_PLAYER_COVER_ROTATION)
            setBoolean(KEY_MINI_PLAYER_LYRICS_ENABLED)
            setBoolean(KEY_MINI_PLAYER_SWIPE_TO_OPEN_PLAYER)
            setBoolean(KEY_MINI_PLAYER_LONG_PRESS_SOURCE)
            setInt(KEY_MINI_PLAYER_RIGHT_BUTTON)
            setBoolean(KEY_TRANSPORT_BUTTON_OUTLINES)
            setBoolean(KEY_PLAYER_QUALITY_CHIP_OUTLINE)
            setBoolean(KEY_PLAYER_TAP_SEEK_ENABLED)
            setBoolean(KEY_PLAYER_SHOW_TOTAL_DURATION)
            setBoolean(KEY_SLEEP_TIMER_SHOW_QUEUE)
            setBoolean(KEY_PLAYER_SHOW_SONG_ANNOTATION)
            setBoolean(KEY_PLAYER_COVER_SWIPE_ENABLED)
            setBoolean(KEY_PLAYER_COVER_LONG_PRESS_PREVIEW_ENABLED)
            setBoolean(KEY_LYRIC_WORD_SEEK_ENABLED)
            setBoolean(KEY_LYRIC_TOUCH_FEEDBACK_ENABLED)
            setBoolean(KEY_LYRIC_PAUSE_CURRENT_ONLY)
            setBoolean(KEY_PLAYER_LYRIC_FAUX_WORD_TIMING)
            setBoolean(KEY_PLAYER_IMMERSIVE_LYRIC_SWIPE)
            setBoolean(KEY_LIBRARY_SONG_GRID)
            setInt(KEY_LIBRARY_SONG_LAYOUT)
            setInt(KEY_LIBRARY_SONG_GRID_COLUMNS_PHONE)
            setInt(KEY_LIBRARY_SONG_GRID_COLUMNS_TABLET)
            setBoolean(KEY_LIBRARY_SONG_TITLE_MARQUEE)
            setBoolean(KEY_PLAYER_LYRICS_CORNER_ACTIONS)
            setBoolean(KEY_PLAYER_KEEP_SCREEN_ON)
            setBoolean(KEY_QUEUE_REMEMBER_SCROLL)
            setBoolean(KEY_PLAYER_LANDSCAPE_HIDE_SYSTEM_BARS)
            setBoolean(KEY_PLAYER_HDR_GLOW)
            setBoolean(KEY_PLAYER_IMMERSIVE_COVER)
            setBoolean(KEY_APPLE_MUSIC_PLAYER_IMMERSIVE_COVER)
            setBoolean(KEY_APPLE_MUSIC_USE_APPLE_FAVORITE)
            setBoolean(KEY_PLAYER_CENTER_TITLE)
            setBoolean(KEY_PLAYER_SHOW_FAVORITE_BUTTON)
            setBoolean(KEY_PLAYER_TITLE_MARQUEE)
            setBoolean(KEY_PLAYER_SUBTITLE_MARQUEE)
            setBoolean(KEY_PLAYER_TITLE_OPENS_ALBUM)
            setBoolean(KEY_PLAYER_FAVORITE_HEART_PINK)
            setBoolean(KEY_PLAYER_COVER_CONTENT_COLOR)
            setBoolean(KEY_MUSIC_VIDEO_FULLSCREEN_BUTTON_ENABLED)
            setBoolean(KEY_MUSIC_VIDEO_LONG_PRESS_INFO_ENABLED)
            setBoolean(KEY_MUSIC_VIDEO_LONG_PRESS_IMMERSIVE_LYRICS_ENABLED)
            setBoolean(KEY_MUSIC_VIDEO_IMMERSIVE_LYRICS_HIDE_SYSTEM_BARS)
            setBoolean(KEY_WIDGET_SAFE_LAYOUT)
            setBoolean(KEY_RECENTS_ICON_FOLLOWS_SYSTEM_THEME)
            setString(KEY_HOME_SEARCH_TARGET)
            setBoolean(KEY_BOTTOM_DOCK_MERGE_SEARCH)
            setInt(KEY_SYSTEM_BARS_MODE)
            setInt(KEY_PLAYER_SYSTEM_BARS_MODE)
            setBoolean(KEY_SYSTEM_BARS_RESERVE_SPACE)
            setBoolean(KEY_HIDE_SYSTEM_BARS)
            setBoolean(KEY_PLAYER_DYNAMIC_FLOW_ENABLED)
            setInt(KEY_PLAYER_APPLE_FLOW_SPEED)
            setBoolean(KEY_AUDIO_VISUALIZER_RAINBOW)
            setBoolean(KEY_AUDIO_VISUALIZER_ENABLED)
            setInt(KEY_AUDIO_VISUALIZER_STYLE)
            setInt(KEY_AUDIO_VISUALIZER_HEIGHT)
            setInt(KEY_PLAYER_PROGRESS_STYLE)
            setBoolean(KEY_PLAYER_WAVEFORM_SCALE_ANIMATION)
            setInt(KEY_PLAYER_WAVEFORM_DENSITY)
            setInt(KEY_PLAYER_WAVEFORM_PEAK_HEIGHT)
            setBoolean(KEY_DYNAMIC_COVER_ENABLED)
            setBoolean(KEY_MUSIC_VIDEO_SYNC_ENABLED)
            setBoolean(KEY_MUSIC_VIDEO_CAPTURE_SUBTITLES)
            setBoolean(KEY_MUSIC_VIDEO_STRETCH_ENABLED)
            setBoolean(KEY_SHOW_LOCAL_MV_IN_LISTS)
            setBoolean(KEY_SHOW_ONLINE_MV_IN_LISTS)
            setBoolean(KEY_ARTIST_COVER_CAROUSEL)
            setBoolean(KEY_ALBUM_CASE_EFFECT)
            setBoolean(KEY_STARTUP_POSTER_ENABLED)
            setBoolean(KEY_APP_WALLPAPER_ENABLED)
            setBoolean(KEY_APP_NOW_PLAYING_FLOW_BACKGROUND)
            setBoolean(KEY_PLAYER_BACKGROUND_ENABLED)
            setBoolean(KEY_PLAYER_BEAUTIFUL_LYRICS_BACKGROUND)
            setBoolean(KEY_HI_RES_LOGO_ENABLED)
            setBoolean(KEY_PLAYLIST_SPECIAL_ENTRIES_VISIBLE)
            setBoolean(KEY_SHOW_PLAY_NEXT_IN_LISTS)
            setInt(KEY_LIST_QUALITY_DISPLAY_MODE)
            setBoolean(KEY_SHOW_REMOVE_FROM_PLAYLIST_BUTTON)
            setBoolean(KEY_EXCLUDE_SEARCH_RESULTS_FROM_PLAYLIST)
            setBoolean(KEY_AUTO_SHOW_SEARCH_KEYBOARD)
            setInt(KEY_SEARCH_REOPEN_BEHAVIOR)
            setBoolean(KEY_ADD_TO_PLAYLIST_APPEND_TO_END)
            setBoolean(KEY_SHOW_ALBUM_ARTISTS)
            setBoolean(KEY_SHOW_ARTIST_INTRODUCTION)
            setInt(KEY_ARTIST_BIO_DOWNLOAD)
            setString(KEY_ARTIST_BIO_LASTFM_LANG)
            setString(KEY_ARTIST_BIO_SOURCE)
            setString(KEY_ARTIST_BIO_MATCH_RULES)
            setInt(KEY_ARTIST_IMAGE_DOWNLOAD)
            setInt(KEY_ARTIST_WORDMARK_DOWNLOAD)
            setString(KEY_ARTIST_IMAGE_SOURCES)
            setString(KEY_ARTIST_IMAGE_REGION)
            setString(KEY_ARTIST_SPOTIFY_REGION)
            if (!payload.has(KEY_ARTIST_SPOTIFY_REGION.name) &&
                SettingsBackupValueType.STRING.accepts(payload.opt(KEY_ARTIST_IMAGE_REGION.name))) {
                prefs[KEY_ARTIST_SPOTIFY_REGION] = com.ella.music.data.lastfm.spotifyMarketForLastFmRegion(
                    payload.getString(KEY_ARTIST_IMAGE_REGION.name)
                )
            }
            setString(KEY_SPOTIFY_CLIENT_ID)
            setString(KEY_SPOTIFY_CLIENT_SECRET)
            setBoolean(KEY_HOME_TILE_PIN_BUTTONS_VISIBLE)
            setBoolean(KEY_USE_ANDROID_MEDIA_LIBRARY)
            setBoolean(KEY_INITIAL_SCAN_PROMPT_HANDLED)
            setBoolean(KEY_LOCAL_PLAYLIST_SCAN_PROMPT_HANDLED)
            setBoolean(KEY_NOTIFICATION_PERMISSION_PROMPT_HANDLED)
            setBoolean(KEY_LOCAL_NETWORK_PERMISSION_PROMPT_HANDLED)
            setBoolean(KEY_ALL_FILES_ACCESS_PROMPT_HANDLED)
            setBoolean(KEY_TAG_IGNORE_CASE)
            setBoolean(KEY_PARSE_FEATURED_ARTISTS)
            setBoolean(KEY_BLUETOOTH_LYRIC_ENABLED)
            setBoolean(KEY_BLUETOOTH_LYRIC_TRANSLATION)
            setBoolean(KEY_BLUETOOTH_LYRIC_PRONUNCIATION)
            setBoolean(KEY_COLOROS_LOCK_SCREEN_LYRIC_ENABLED)
            setBoolean(KEY_BLUETOOTH_AUTO_PLAY)
            setBoolean(KEY_OPEN_PLAYER_ON_PLAY)
            setBoolean(KEY_OPEN_PLAYER_FROM_NOTIFICATION)
            setBoolean(KEY_STARTUP_AUTO_PLAY)
            setBoolean(KEY_STARTUP_OPEN_PLAYER)
            setBoolean(KEY_HOME_AI_MIX_VISIBLE)
            setBoolean(KEY_CONTINUE_PLAYBACK_ROW_VISIBLE)
            setBoolean(KEY_LIBRARY_CONTINUE_PLAYBACK_ROW_VISIBLE)
            setBoolean(KEY_CATEGORY_CONTINUE_PLAYBACK_ROW_VISIBLE)
            setBoolean(KEY_MCP_SERVER_ENABLED)
            setBoolean(KEY_WEB_MUSIC_SERVER_ENABLED)
            setBoolean(KEY_SLEEP_TIMER_STOP_AFTER_CURRENT)
            setBoolean(KEY_EQ_ENABLED)
            setBoolean(KEY_PEQ_ENABLED)
            setBoolean(KEY_MASTER_GAIN_ENABLED)
            setBoolean(KEY_COMP_ENABLED)
            setBoolean(KEY_SURROUND_360_ENABLED)
            setBoolean(KEY_PANORAMIC_360_ENABLED)
            setBoolean(KEY_LOUDNESS_BALANCE_ENABLED)
            setBoolean(KEY_CROSSFEED_ENABLED)
            setBoolean(KEY_MONO_BASS_ENABLED)
            setBoolean(KEY_SPEAKER_OUTPUT_ENABLED)
            setBoolean(KEY_DYNAMIC_EQ_ENABLED)
            setBoolean(KEY_MOOG_LADDER_ENABLED)
            setBoolean(KEY_PEAK_LIMITER_ENABLED)
            setBoolean(KEY_PLATFORM_SPATIAL_AUDIO_ENABLED)
            setBoolean(KEY_BASS_BOOST_ENABLED)
            setBoolean(KEY_VIRTUALIZER_ENABLED)
            setBoolean(KEY_LYRIC_SHARE_USE_LYRIC_FONT)
            setBoolean(KEY_WEBDAV_AUTO_BACKUP_ENABLED)
            setBoolean(KEY_USB_DAC_MODE)

            setInt(KEY_THEME_MODE)
            setInt(KEY_BG_EFFECT_VERSION)
            setInt(KEY_APP_FONT_SCALE_PERCENT)
            setInt(KEY_APP_DISPLAY_SCALE_PERCENT)
            setInt(KEY_MONET_COLOR_MODE)
            setInt(KEY_PLAYER_BACKGROUND_THEME)
            setInt(KEY_EQ_PRESET)
            setInt(KEY_PEQ_PREAMP_TENTHS_DB)
            setInt(KEY_MASTER_GAIN_TENTHS_DB)
            setInt(KEY_EQ_Q)
            setInt(KEY_TONE_BASS_DB)
            setInt(KEY_TONE_TREBLE_DB)
            setInt(KEY_COMP_THRESHOLD_DB)
            setInt(KEY_COMP_RATIO)
            setInt(KEY_COMP_MAKEUP_DB)
            setInt(KEY_STEREO_WIDTH)
            setInt(KEY_SURROUND_360_INTENSITY)
            setInt(KEY_SURROUND_360_ROTATION_SPEED)
            setInt(KEY_PANORAMIC_360_INTENSITY)
            setInt(KEY_PANORAMIC_360_AZIMUTH_DEGREES)
            setInt(KEY_PANORAMIC_360_ELEVATION_DEGREES)
            setInt(KEY_LOUDNESS_PERCENT)
            setInt(KEY_CHANNEL_BALANCE)
            setInt(KEY_CROSSFEED_LOW_CUT_HZ)
            setInt(KEY_CROSSFEED_HIGH_CUT_HZ)
            setInt(KEY_CROSSFEED_ATTENUATION_TENTHS_DB)
            setInt(KEY_MONO_BASS_CROSSOVER_HZ)
            setInt(KEY_MONO_BASS_AMOUNT)
            setInt(KEY_SPEAKER_OUTPUT_MODE)
            setInt(KEY_SPEAKER_OUTPUT_STRENGTH)
            setInt(KEY_DYNAMIC_EQ_INTENSITY)
            setInt(KEY_DE_ESSER_AMOUNT)
            setInt(KEY_DE_ESSER_FREQUENCY_HZ)
            setInt(KEY_MOOG_LADDER_MODE)
            setInt(KEY_MOOG_LADDER_CUTOFF_HZ)
            setInt(KEY_MOOG_LADDER_RESONANCE)
            setInt(KEY_MOOG_LADDER_DRIVE_DB)
            setInt(KEY_MOOG_LADDER_MIX)
            setInt(KEY_BASS_BOOST_STRENGTH)
            setInt(KEY_VIRTUALIZER_STRENGTH)
            setInt(KEY_REVERB_PRESET)
            setInt(KEY_MIN_DURATION)
            setInt(KEY_SHUFFLE_MODE)
            setInt(KEY_PREVIOUS_BUTTON_ACTION)
            setInt(KEY_PAUSED_SWITCH_MODE)
            setInt(KEY_PLAY_NEXT_MODE)
            setInt(KEY_STARTUP_PLAY_MODE)
            setInt(KEY_COLOROS_LOCK_SCREEN_LYRIC_MODE)
            setInt(KEY_LIVE_UPDATE_LYRIC_MODE)
            setInt(KEY_LIVE_UPDATE_LYRIC_DISPLAY_MODE)
            setInt(KEY_LIVE_UPDATE_LYRIC_SECONDARY_MODE)
            setInt(KEY_LYRIC_SOURCE_MODE)
            setInt(KEY_LYRIC_MATCH_SAVE_DESTINATION)
            setInt(KEY_PLAYER_TITLE_POSITION)
            setInt(KEY_PLAYER_PAGE_STYLE)
            setInt(KEY_PLAYER_LANDSCAPE_STYLE)
            setInt(KEY_PLAYER_CLOCK_COLOR)
            setInt(KEY_MUSIC_VIDEO_ORIENTATION)
            setInt(KEY_VIDEO_HOLD_SPEED_PERCENT)
            setInt(KEY_PLAYER_LYRIC_TEXT_ALIGN)
            setInt(KEY_PLAYER_MINI_LYRIC_SCALE)
            setInt(KEY_PLAYER_MINI_LYRIC_PRIMARY_SIZE)
            setInt(KEY_PLAYER_MINI_LYRIC_SECONDARY_SIZE)
            setInt(KEY_PLAYER_MINI_LYRIC_LINE_SPACING)
            setInt(KEY_PLAYER_MINI_LYRIC_TEXT_ALIGN)
            setInt(KEY_PLAYER_ALBUM_COVER_CORNER_RADIUS)
            setInt(KEY_PLAYER_MUSIC_VIDEO_CORNER_RADIUS)
            setInt(KEY_BOTTOM_BAR_CORNER_RADIUS)
            setInt(KEY_BOTTOM_BAR_LIQUID_BLUR_RADIUS)
            setInt(KEY_BOTTOM_BAR_LIQUID_REFRACTION_HEIGHT)
            setInt(KEY_BOTTOM_BAR_LIQUID_REFRACTION_AMOUNT)
            setInt(KEY_BOTTOM_BAR_LIQUID_CHROMATIC_ABERRATION)
            setInt(KEY_TOP_BAR_BLUR_STYLE)
            setInt(KEY_DESKTOP_LYRIC_FONT_SCALE)
            setInt(KEY_DESKTOP_LYRIC_WIDTH)
            setInt(KEY_DESKTOP_LYRIC_TRANSLATION_SCALE)
            setInt(KEY_DESKTOP_LYRIC_OPACITY)
            setInt(KEY_DESKTOP_LYRIC_TEXT_COLOR)
            setInt(KEY_DESKTOP_LYRIC_BACKGROUND_MODE)
            setInt(KEY_DESKTOP_LYRIC_BACKGROUND_OPACITY)
            setInt(KEY_DESKTOP_LYRIC_GLOW_RADIUS_TENTHS)
            setInt(KEY_DESKTOP_LYRIC_CURRENT_LINE_POSITION)
            setInt(KEY_DESKTOP_LYRIC_UNSUNG_OPACITY)
            setInt(KEY_DESKTOP_LYRIC_X)
            setInt(KEY_DESKTOP_LYRIC_Y)
            setInt(KEY_DECODER_MODE)
            setInt(KEY_AUDIO_OUTPUT_BACKEND)
            setInt(KEY_AUDIO_OUTPUT_BIT_DEPTH)
            setInt(KEY_AUDIO_OUTPUT_SAMPLE_RATE)
            setInt(KEY_LYRIC_FONT_WEIGHT)
            setInt(KEY_LYRIC_FONT_SCALE)
            setInt(KEY_LYRIC_SECONDARY_FONT_SCALE)
            setInt(KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE)
            setInt(KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE)
            setInt(KEY_LYRIC_COMPACT_PRIMARY_TEXT_SIZE)
            setInt(KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE)
            setInt(KEY_LYRIC_WIDE_PRIMARY_TEXT_SIZE)
            setInt(KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE)
            setInt(KEY_LYRIC_PERSPECTIVE_Y_ANGLE)
            setInt(KEY_SORT_LIBRARY_SONG)
            setInt(KEY_SORT_ALBUM_LIST)
            setInt(KEY_SORT_ARTIST_LIST)
            setInt(KEY_SORT_ALBUM_DETAIL_SONG)
            setInt(KEY_SORT_ARTIST_DETAIL_SONG)
            setInt(KEY_SORT_ARTIST_DETAIL_ALBUM)
            setInt(KEY_SORT_FOLDER_LIST)
            setInt(KEY_SORT_FOLDER_DETAIL_SONG)
            setInt(KEY_SORT_FOLDER_PLAYLIST_LIST)
            setInt(KEY_SORT_FOLDER_PLAYLIST_DETAIL_SONG)
            setInt(KEY_SORT_FOLDER_PLAYLIST_DETAIL_FOLDER)
            setInt(KEY_SORT_PLAYLIST_LIST)
            setInt(KEY_SORT_PLAYLIST_DETAIL_SONG)
            setInt(KEY_CATEGORY_GRID_COLUMNS)
            setInt(KEY_MINI_PLAYER_LYRIC_SECONDARY)
            setInt(KEY_PLAYER_PROGRESS_INFO_INDEX)
            setInt(KEY_LYRIC_NON_CURRENT_BLUR_PERCENT)
            setInt(KEY_LYRIC_INACTIVE_OPACITY)
            setInt(KEY_LYRIC_UNSUNG_OPACITY)
            setInt(KEY_PLAYER_LYRIC_FOCUS_POSITION)
            setInt(KEY_PLAYER_LYRIC_BLOCK_ALIGN)
            setInt(KEY_PLAYER_LYRIC_UNSUNG_OPACITY)
            setInt(KEY_PLAYER_LYRIC_DIMMED_OPACITY)
            setInt(KEY_SEARCH_CLICK_PLAYBACK_MODE)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_TOP_OFFSET)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_POSITION)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_WIDTH)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_X_OFFSET)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_ALIGN)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_VERTICAL_ALIGN)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_SECONDARY_OPACITY)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_FONT_SCALE)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_TRANSLATION_SCALE)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_OPACITY)
            setInt(KEY_DESKTOP_LYRIC_STATUS_BAR_TEXT_COLOR)
            setInt(KEY_SLEEP_TIMER_CUSTOM_MINUTES)
            setInt(KEY_STARTUP_POSTER_DURATION_MS)
            setInt(KEY_APP_WALLPAPER_OPACITY)
            setInt(KEY_APP_WALLPAPER_DIM)
            setInt(KEY_APP_WALLPAPER_CONTENT_OVERLAY)
            setInt(KEY_PLAYER_BACKGROUND_OPACITY)
            setInt(KEY_PLAYER_BACKGROUND_DIM)
            setInt(KEY_AUDIO_VISUALIZER_BLUR)
            setInt(KEY_HOME_FEATURE_STYLE)
            setInt(KEY_AUDIO_VISUALIZER_OPACITY)
            setInt(KEY_HOME_RECENT_SECTION_MODE)
            setInt(KEY_RANDOM_SORT_SEED)
            setBoolean(KEY_RANDOM_SORT_FOLLOWS_PLAYBACK)
            setString(KEY_HOME_ONLINE_TILE_ORDER)
            setString(KEY_HOME_HIDDEN_ONLINE_TILES)
            setString(KEY_FOLDER_PLAYLISTS)
            setString(KEY_LIBRARY_SOURCE)
            setInt(KEY_PLAYER_BEAUTIFUL_LYRICS_SPEED)
            setInt(KEY_PLAYER_BEAUTIFUL_LYRICS_BLUR)
            setInt(KEY_PLAYER_BEAUTIFUL_LYRICS_BRIGHTNESS)
            setInt(KEY_WEBDAV_AUTO_BACKUP_INTERVAL_HOURS)
            setInt(KEY_LISTENING_HISTORY_SOURCE)
            setString(KEY_ANALYTICS_CARD_CONFIG)
            setString(KEY_RECENT_PLAYBACK_LIMITS)
            setString(KEY_RECENT_PLAYBACK_SHOW_DATES)
            setString(KEY_RECENT_PLAYBACK_COLLECTION_TYPES)
            setString(KEY_RECENT_PLAYBACK_FOLDER_TYPES)
            setString(KEY_RECENT_PLAYBACK_MV_TYPES)
            setInt(KEY_SONG_RATING_DISPLAY_MODE)

            val dynamicSortKeyPrefixes = listOf(
                "sort_metadata_category_",
                "sort_metadata_category_detail_song_",
                "sort_metadata_category_detail_album_"
            )
            val payloadKeys = payload.keys()
            while (payloadKeys.hasNext()) {
                val keyName = payloadKeys.next()
                if (payload.isNull(keyName)) continue
                when {
                    dynamicSortKeyPrefixes.any { keyName.startsWith(it) } ->
                        prefs[intPreferencesKey(keyName)] = payload.optInt(keyName)
                    isRestorableDynamicStringPreferenceKey(keyName) ->
                        prefs[stringPreferencesKey(keyName)] = payload.optString(keyName)
                }
            }

            setString(KEY_FTP_CONFIG)
            setString(KEY_SFTP_CONFIG)
            setString(KEY_WEBDAV_URL)
            setString(KEY_WEBDAV_USERNAME)
            setString(KEY_WEBDAV_PASSWORD)
            setString(KEY_WEBDAV_CUSTOM_HEADERS)
            setString(KEY_WEBDAV_LAST_URL)
            setString(KEY_WEBDAV_BACKUP_URL)
            setString(KEY_WEBDAV_BACKUP_PATH)
            setString(KEY_WEBDAV_BACKUP_USERNAME)
            setString(KEY_WEBDAV_BACKUP_PASSWORD)
            setString(KEY_WEBDAV_AUTO_BACKUP_LAST_AT)
            setString(KEY_WEBDAV_RESTORE_DEFAULT_TYPES)
            setString(KEY_WEBDAV_UPLOAD_TYPES)
            setString(KEY_MEDIA_NOTIFICATION_BUTTONS)
            setString(KEY_PLAYER_ACTION_MENU_LAYOUT)
            setString(KEY_PLAYER_SHORTCUT_ITEMS)
            setString(KEY_NON_IMMERSIVE_PLAYER_SHORTCUT_ITEMS)
            setInt(KEY_SORT_MENU_STYLE)
            setString(KEY_LIST_ACTION_MENU_LAYOUT)
            setString(KEY_SONG_INFO_LAYOUT)
            setString(KEY_QUEUE_TOOLBAR_LAYOUT)
            setString(KEY_MUSICFREE_PLUGINS_JSON)
            setString(KEY_MUSICFREE_SELECTED_PLUGIN_ID)
            setString(KEY_NETEASE_QUALITY)
            setString(KEY_NETEASE_PLAYBACK_PROVIDER)
            setString(KEY_ONLINE_PLAYBACK_QUALITY)
            setString(KEY_NETEASE_DOWNLOAD_QUALITY)
            setInt(KEY_NETEASE_MV_RESOLUTION)
            setInt(KEY_NETEASE_MV_DOWNLOAD_RESOLUTION)
            setString(KEY_LX_SOURCE_URL)
            setString(KEY_LX_SOURCE_NAME)
            setString(KEY_LX_SOURCE_SCRIPT)
            setString(KEY_LX_SOURCES_JSON)
            setString(KEY_LX_SELECTED_SOURCE_ID)
            setString(KEY_LX_SELECTED_SEARCH_PLATFORM)
            setString(KEY_ONLINE_SELECTED_PROVIDER)
            setString(KEY_NAVIDROME_URL)
            setString(KEY_NAVIDROME_USERNAME)
            setString(KEY_NAVIDROME_PASSWORD)
            setString(KEY_NAVIDROME_SERVERS)
            setString(KEY_NAVIDROME_ACTIVE_ID)
            setString(KEY_OPENSUBSONIC_SERVERS)
            setString(KEY_OPENSUBSONIC_ACTIVE_ID)
            setString(KEY_EMBY_URL)
            setString(KEY_EMBY_USERNAME)
            setString(KEY_EMBY_TOKEN)
            setString(KEY_EMBY_USER_ID)
            setString(KEY_EMBY_SERVER_NAME)
            setString(KEY_EMBY_SERVERS)
            setString(KEY_EMBY_ACTIVE_ID)
            setString(KEY_OPENAI_API_KEY)
            setString(KEY_OPENAI_BASE_URL)
            setString(KEY_OPENAI_MODEL)
            setInt(KEY_AI_API_PROTOCOL)
            setString(KEY_LYRIC_SOURCE_PRIORITY)
            setString(KEY_LYRIC_LINE_BLACKLIST)
            setString(KEY_LYRIC_FONT_NAME)
            setFontPath(KEY_LYRIC_FONT_PATH)
            setString(KEY_LYRIC_WESTERN_FONT_NAME)
            setFontPath(KEY_LYRIC_WESTERN_FONT_PATH)
            setString(KEY_LYRIC_CJK_FONT_NAME)
            setFontPath(KEY_LYRIC_CJK_FONT_PATH)
            setString(KEY_GLOBAL_WESTERN_FONT_NAME)
            setFontPath(KEY_GLOBAL_WESTERN_FONT_PATH)
            setString(KEY_GLOBAL_CJK_FONT_NAME)
            setFontPath(KEY_GLOBAL_CJK_FONT_PATH)
            setString(KEY_LYRIC_ORIGINAL_WESTERN_FONT_NAME)
            setFontPath(KEY_LYRIC_ORIGINAL_WESTERN_FONT_PATH)
            setString(KEY_LYRIC_ORIGINAL_CJK_FONT_NAME)
            setFontPath(KEY_LYRIC_ORIGINAL_CJK_FONT_PATH)
            setString(KEY_LYRIC_TRANSLATION_WESTERN_FONT_NAME)
            setFontPath(KEY_LYRIC_TRANSLATION_WESTERN_FONT_PATH)
            setString(KEY_LYRIC_TRANSLATION_CJK_FONT_NAME)
            setFontPath(KEY_LYRIC_TRANSLATION_CJK_FONT_PATH)
            setString(KEY_LYRIC_SHARE_CUSTOM_INFO)
            setString(KEY_LYRIC_SHARE_EXPORT_FOLDER_URI)
            setString(KEY_STARTUP_POSTER_URI)
            setString(KEY_APP_WALLPAPER_URI)
            setString(KEY_PLAYER_BACKGROUND_URI)
            if (restoreDeviceLocalAssets) setString(KEY_HOME_FEATURE_WALLPAPER_URI)
            setString(KEY_CUSTOM_ACCENT_COLOR)
            setString(KEY_HI_RES_LOGO_URI)
            setBoolean(KEY_METADATA_EDITOR_KEEP_MODIFIED_TIME)
            setBoolean(KEY_NETEASE_KEY_EDITOR_KEEP_MODIFIED_TIME)
            setString(KEY_METADATA_EDITOR_ID)
            setString(KEY_LYRIC_TIMING_EDITOR_ID)
            setString(KEY_SHORTCUT_LIBRARY_LABEL)
            setString(KEY_SHORTCUT_PLAYLISTS_LABEL)
            setString(KEY_SHORTCUT_FOLDER_LABEL)
            setString(KEY_APP_SHORTCUT_ORDER)
            setString(KEY_LYRICO_PLUGIN_ENABLED_IDS)
            setString(KEY_SCAN_INCLUDE_FOLDERS)
            setString(KEY_SCAN_EXCLUDE_FOLDERS)
            setString(KEY_USB_FOLDER_URIS)
            setString(KEY_ARTIST_SEPARATORS)
            setString(KEY_ARTIST_PROTECTED_NAMES)
            setString(KEY_GENRE_SEPARATORS)
            setString(KEY_GENRE_PROTECTED_NAMES)
            setBoolean(KEY_HOME_SECTION_ORDER_UPDATED)
            setString(KEY_HOME_SECTION_ORDER)
            setString(KEY_HOME_HIDDEN_SECTIONS)
            setString(KEY_HOME_TOP_BAR_ACTION_ORDER)
            setString(KEY_HOME_HIDDEN_TOP_BAR_ACTIONS)
            setString(KEY_HOME_LIBRARY_TILE_ORDER)
            setString(KEY_HOME_SHORTCUT_ITEMS)
            setString(KEY_CUSTOM_METADATA_CATEGORIES)
            setString(KEY_ALBUM_MERGE_FIELDS)
            setString(KEY_CUSTOM_FIELD_LABELS)
            setString(KEY_HOME_FEATURE_ITEMS)
            setBoolean(KEY_HOME_POSTER_WALL_CONFIGURED)
            setBoolean(KEY_POSTER_WALL_INFINITE_SCROLL)
            setInt(KEY_POSTER_WALL_LYRIC_STYLE)
            setString(KEY_HOME_HIDDEN_LIBRARY_TILES)
            setString(KEY_APP_LANGUAGE)
            setString(KEY_SETTINGS_SEARCH_HISTORY)
            setString(KEY_APP_ICON_STYLE)
             setString(KEY_BOTTOM_BAR_STYLE)
             setString(KEY_BOTTOM_BAR_GLASS_EFFECT)
             setString(KEY_BOTTOM_DOCK_ITEMS)
             setString(KEY_BOTTOM_DOCK_STARTUP_ITEM)
             setString(KEY_LYRIC_OFFSET_OVERRIDES)
            setString(KEY_PLAYLIST_CUSTOM_ORDER)
            setString(KEY_FOLDER_PLAYLIST_CUSTOM_ORDER)
            setString(KEY_EQ_BANDS)
            setString(KEY_PEQ_BANDS)
            setInt(EqualizerPresetKeys.KEY_SONG_AUDIO_MODE)
            setString(EqualizerPresetKeys.KEY_EQ_CUSTOM_PRESETS)
            setString(EqualizerPresetKeys.KEY_SONG_AUDIO_PROFILES)
            setString(KEY_DYNAMIC_COVER_CUSTOM_FOLDERS)
            setString(KEY_MUSIC_VIDEO_CUSTOM_FOLDERS)
            setString(KEY_MUSIC_VIDEO_OFFSETS_JSON)
            setString(KEY_ARTIST_COVER_FOLDER_URI)
            setString(KEY_ARTIST_WORDMARK_FOLDER_URI)
            setString(KEY_ARTIST_COVER_DOWNLOAD_FOLDER_URI)
            setString(KEY_COVER_EXPORT_FOLDER_URI)
            setString(KEY_SEARCH_ALL_CATEGORY_TYPES)
            setInt(KEY_SEARCH_ALL_CATEGORY_TYPES_VERSION)
            if (payload.has(KEY_SEARCH_ALL_CATEGORY_TYPES.name) && !payload.has(KEY_SEARCH_ALL_CATEGORY_TYPES_VERSION.name)) {
                prefs.remove(KEY_SEARCH_ALL_CATEGORY_TYPES_VERSION)
            }
            setString(KEY_SEARCH_ALL_SONG_MATCH_TYPES)
            setString(KEY_SPECTRUM_VIEWER_ID)
            setString(KEY_EXTERNAL_AUDIO_TOOL_CUSTOM_APPS)

            fun clearMissingCustomImage(
                enabledKey: Preferences.Key<Boolean>,
                uriKey: Preferences.Key<String>
            ) {
                val uriString = prefs[uriKey].orEmpty()
                if (uriString.isNotBlank() && !isRestoredCustomImageAvailable(uriString)) {
                    prefs[enabledKey] = false
                    prefs.remove(uriKey)
                }
            }

            clearMissingCustomImage(KEY_STARTUP_POSTER_ENABLED, KEY_STARTUP_POSTER_URI)
            clearMissingCustomImage(KEY_APP_WALLPAPER_ENABLED, KEY_APP_WALLPAPER_URI)
            clearMissingCustomImage(KEY_PLAYER_BACKGROUND_ENABLED, KEY_PLAYER_BACKGROUND_URI)
            clearMissingCustomImage(KEY_HI_RES_LOGO_ENABLED, KEY_HI_RES_LOGO_URI)
            if (restoreDeviceLocalAssets) {
                val homeFeatureWallpaperUri = prefs[KEY_HOME_FEATURE_WALLPAPER_URI].orEmpty()
                if (homeFeatureWallpaperUri.isNotBlank() &&
                    !isRestoredCustomImageAvailable(homeFeatureWallpaperUri)
                ) {
                    prefs.remove(KEY_HOME_FEATURE_WALLPAPER_URI)
                }
            }
        }
    }

    private fun restoreFontPath(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        key: Preferences.Key<String>,
        payload: JSONObject,
        restoreDeviceLocalAssets: Boolean
    ) {
        if (!payload.has(key.name) || payload.isNull(key.name)) return
        val path = payload.optString(key.name)
        if (path.isBlank()) {
            prefs.remove(key)
            return
        }
        val keepable = path == "__system_default__" ||
            path.startsWith("/system/") ||
            path.startsWith("/product/")
        if (!restoreDeviceLocalAssets && !keepable) return
        prefs[key] = remapLocalFontPath(path)
    }

    private fun remapLocalFontPath(path: String): String {
        if (path == "__system_default__" || path.startsWith("/system/") || path.startsWith("/product/")) {
            return path
        }
        val file = File(path)
        if (file.isFile && file.canRead() && file.length() > 0L) return file.absolutePath
        val fileName = file.name.ifBlank { return path }
        listOf("lyric_fonts", "lyric_builtin_fonts").forEach { directory ->
            val candidate = File(File(context.filesDir, directory), fileName)
            if (candidate.isFile && candidate.canRead() && candidate.length() > 0L) {
                return candidate.absolutePath
            }
        }
        return path
    }

    private fun isRestoredCustomImageAvailable(uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        if (uri.scheme != "file") return false
        val path = uri.path ?: return false
        val file = File(path)
        val customImageDir = File(context.filesDir, "custom_images")
        return runCatching {
            val target = file.canonicalFile
            val dir = customImageDir.canonicalFile
            target.path.startsWith(dir.path) && target.isFile && target.canRead() && target.length() > 0L
        }.getOrDefault(false)
    }
}
