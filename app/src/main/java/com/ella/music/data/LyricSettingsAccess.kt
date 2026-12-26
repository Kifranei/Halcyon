package com.ella.music.data

import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PRONUNCIATION_WORD_ALIGNED
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.ella.music.R
import com.ella.music.data.SettingsManager.Companion.DEFAULT_LYRIC_SOURCE_PRIORITY
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_PRIMARY_TEXT_SIZE_DEFAULT_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MAX_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MIN_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MAX_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MIN_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_FONT_SCALE_MIN
import com.ella.music.data.SettingsManager.Companion.LYRIC_FONT_SCALE_ULTRA_WIDE_MAX
import com.ella.music.data.SettingsManager.Companion.LYRIC_SECONDARY_FONT_SCALE_MIN
import com.ella.music.data.SettingsManager.Companion.LYRIC_SECONDARY_FONT_SCALE_ULTRA_WIDE_MAX
import com.ella.music.data.SettingsManager.Companion.LYRIC_SOURCE_AUTO
import com.ella.music.data.SettingsManager.Companion.LYRIC_SOURCE_EMBEDDED
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_PRIMARY_TEXT_SIZE_DEFAULT_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_PRIMARY_TEXT_SIZE_MAX_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_PRIMARY_TEXT_SIZE_MIN_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_SECONDARY_TEXT_SIZE_MAX_SP
import com.ella.music.data.SettingsManager.Companion.LYRIC_WIDE_SECONDARY_TEXT_SIZE_MIN_SP
import com.ella.music.data.SettingsManager.Companion.normalizeLyricSourcePriority
import com.ella.music.data.SettingsManager.Companion.PLAYER_LYRIC_ALIGN_LEFT
import com.ella.music.data.SettingsManager.Companion.KEY_APPLE_MUSIC_LYRICS_WORD_LIFT
import com.ella.music.data.SettingsManager.Companion.KEY_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS
import com.ella.music.data.SettingsManager.Companion.KEY_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_RAINBOW_ENABLED
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SUSTAIN_MOTION
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_LINE_END_HOLD_MS
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_HDR_HIGHLIGHT_ENABLED
import com.ella.music.data.SettingsManager.Companion.KEY_GLOBAL_CJK_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_GLOBAL_CJK_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_GLOBAL_WESTERN_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_GLOBAL_WESTERN_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_IGNORE_LYRIC_HEADER_TAGS
import com.ella.music.data.SettingsManager.Companion.KEY_HIDE_LYRIC_EXTRA_INFO
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_CJK_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_CJK_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_COMPACT_PRIMARY_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_APPLY_TO_DESKTOP
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_APPLY_TO_PAGE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_ITALIC
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_SCALE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_FONT_WEIGHT
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_LINE_BLACKLIST
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_OFFSET_OVERRIDES
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_OPENING_TEMPLATE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_OPENING_AS_FALLBACK
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_ORIGINAL_CJK_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_ORIGINAL_CJK_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_ORIGINAL_WESTERN_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_ORIGINAL_WESTERN_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PAGE_KEEP_SCREEN_ON
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PAGE_TRANSLATION
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_INACTIVE_OPACITY
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_BLOCK_ALIGN
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_DIMMED_OPACITY
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_FAUX_WORD_TIMING
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_FOCUS_POSITION
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_UNSUNG_OPACITY
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PERSPECTIVE_EFFECT
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PERSPECTIVE_Y_ANGLE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_PRONUNCIATION_BELOW
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_UNSUNG_OPACITY
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SECONDARY_FONT_SCALE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SHARE_CUSTOM_INFO
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SHARE_EXPORT_FOLDER_URI
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SHARE_LONG_PRESS_ENABLED
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SHARE_USE_LYRIC_FONT
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SOURCE_MODE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_SOURCE_PRIORITY
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_TRANSLATION_CJK_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_TRANSLATION_CJK_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_TRANSLATION_WESTERN_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_TRANSLATION_WESTERN_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_WESTERN_FONT_NAME
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_WESTERN_FONT_PATH
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_WIDE_PRIMARY_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE
import com.ella.music.data.SettingsManager.Companion.KEY_LYRICO_PLUGIN_ENABLED_IDS
import com.ella.music.data.SettingsManager.Companion.KEY_LYRIC_MATCH_SAVE_DESTINATION
import com.ella.music.data.SettingsManager.Companion.LYRIC_MATCH_SAVE_EMBEDDED
import com.ella.music.data.SettingsManager.Companion.LYRIC_MATCH_SAVE_SIDECAR_TTML
import com.ella.music.data.SettingsManager.Companion.KEY_PLAYER_LYRIC_TEXT_ALIGN
import com.ella.music.plugin.source.LyricoPluginManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/**
 * Lyric sourcing, parsing and typography: source mode/priority, Lyrico plugins, blacklist and
 * per-song offsets, page behaviour, fonts (lyric/global/original/translation), sizes and perspective.
 *
 * Extracted verbatim from [SettingsManager], which implements this interface via class
 * delegation so every call site keeps using settingsManager.<member> unchanged. All flow
 * properties MUST stay eagerly-initialised stored properties (never computed get() =):
 * Compose collectAsState keys on the flow instance, and a fresh instance per access would
 * restart collection on every recomposition.
 */
interface LyricSettingsAccess {
    val lyricSourceMode: Flow<Int>
    val lyricSourcePriority: Flow<String>
    val lyricoPluginEnabledIds: Flow<Set<String>>
    val lyricMatchSaveDestination: Flow<Int>
    val ignoreLyricHeaderTags: Flow<Boolean>
    val hideLyricExtraInfo: Flow<Boolean>
    val lyricLineBlacklist: Flow<List<String>>
    val lyricOffsetOverrides: Flow<Map<String, Long>>
    val playerLyricTextAlign: Flow<Int>
    val lyricPronunciationBelow: Flow<Boolean>
    /** Base opacity (percent) applied to non-current lyric rows before the distance falloff. */
    val lyricInactiveOpacity: Flow<Int>
    /** Opacity (percent) of not-yet-sung words inside the current karaoke line. */
    val lyricUnsungOpacity: Flow<Int>
    /**
     * #781: current-line focus anchor in ten-thousandths of the lyric viewport height
     * (0 = top edge, 10000 = bottom edge).
     */
    val playerLyricFocusPosition: Flow<Int>
    /** #781: which point of the current row-block sits on the focus anchor (0..3). */
    val playerLyricBlockAlign: Flow<Int>
    /**
     * #781: whole-line opacity in tenths of a percent for the current line when it carries
     * no explicit word timing (the unsung/bright state of a line-timed row).
     */
    val playerLyricUnsungOpacity: Flow<Int>
    /**
     * #815.3: whether the user has ever moved the 「当前行未逐字歌词透明度」 slider. Until then
     * the stored default (100%) must not leak into the karaoke dim fill of word-timed rows, which
     * would hide the sweep; the renderer keeps the shared unsung opacity in that case.
     */
    val playerLyricUnsungOpacityCustomized: Flow<Boolean>
    /**
     * #781: base opacity in tenths of a percent applied to non-current lyric rows before the
     * distance falloff. Migrates from the percent-precision [lyricInactiveOpacity] while the
     * new key is unset.
     */
    val playerLyricDimmedOpacity: Flow<Int>
    /** #781: synthesize per-word karaoke timings for line-timed lyrics. */
    val playerLyricFauxWordTiming: Flow<Boolean>
    val lyricPageTranslation: Flow<Boolean>
    val lyricPageKeepScreenOn: Flow<Boolean>
    val appleMusicLyricsWordLift: Flow<Boolean>
    val appleMusicLyricsSustainThresholdMs: Flow<Int>
    /** Held-note tail transition: extended soft release vs immediate cut at endTimeMs. */
    val appleMusicLyricsSustainTailMode: Flow<Int>
    val lyricRainbowEnabled: Flow<Boolean>
    val lyricSustainMotion: Flow<Boolean>
    val lyricLineEndHoldMs: Flow<Int>
    val lyricHdrHighlightEnabled: Flow<Boolean>
    val lyricHdrBrightness: Flow<Int>
    val lyricOpeningTemplate: Flow<String>
    val lyricOpeningAsFallback: Flow<Boolean>
    val lyricShareLongPressEnabled: Flow<Boolean>
    val lyricShareCustomInfo: Flow<String>
    val lyricShareExportFolderUri: Flow<String>
    val lyricFontName: Flow<String>
    val lyricFontPath: Flow<String>
    val lyricWesternFontName: Flow<String>
    val lyricWesternFontPath: Flow<String>
    val lyricCjkFontName: Flow<String>
    val lyricCjkFontPath: Flow<String>
    val globalWesternFontName: Flow<String>
    val globalWesternFontPath: Flow<String>
    val globalCjkFontName: Flow<String>
    val globalCjkFontPath: Flow<String>
    val lyricOriginalWesternFontName: Flow<String>
    val lyricOriginalWesternFontPath: Flow<String>
    val lyricOriginalCjkFontName: Flow<String>
    val lyricOriginalCjkFontPath: Flow<String>
    val lyricTranslationWesternFontName: Flow<String>
    val lyricTranslationWesternFontPath: Flow<String>
    val lyricTranslationCjkFontName: Flow<String>
    val lyricTranslationCjkFontPath: Flow<String>
    val lyricFontWeight: Flow<Int>
    val lyricFontScale: Flow<Int>
    val lyricSecondaryFontScale: Flow<Int>
    val lyricCompactBackgroundTextSize: Flow<Int>
    val lyricWideBackgroundTextSize: Flow<Int>
    val lyricPronunciationWordAligned: Flow<Boolean>
    suspend fun setLyricCompactBackgroundTextSize(sizeSp: Int)
    suspend fun setLyricWideBackgroundTextSize(sizeSp: Int)
    suspend fun setLyricPronunciationWordAligned(enabled: Boolean)
    val lyricCompactPrimaryTextSize: Flow<Int>
    val lyricCompactSecondaryTextSize: Flow<Int>
    val lyricWidePrimaryTextSize: Flow<Int>
    val lyricWideSecondaryTextSize: Flow<Int>
    val lyricFontItalic: Flow<Boolean>
    val lyricFontApplyToPage: Flow<Boolean>
    val lyricFontApplyToDesktop: Flow<Boolean>
    val lyricShareUseLyricFont: Flow<Boolean>
    val lyricPerspectiveEffect: Flow<Boolean>
    val lyricPerspectiveYAngle: Flow<Int>
    suspend fun setPlayerLyricTextAlign(align: Int)
    suspend fun setLyricPronunciationBelow(below: Boolean)
    suspend fun setLyricInactiveOpacity(percent: Int)
    suspend fun setLyricUnsungOpacity(percent: Int)
    suspend fun setPlayerLyricFocusPosition(position: Int)
    suspend fun setPlayerLyricBlockAlign(align: Int)
    suspend fun setPlayerLyricUnsungOpacity(tenths: Int)
    suspend fun setPlayerLyricDimmedOpacity(tenths: Int)
    suspend fun setPlayerLyricFauxWordTiming(enabled: Boolean)
    suspend fun setLyricLineBlacklist(lines: List<String>)
    suspend fun setIgnoreLyricHeaderTags(enabled: Boolean)
    suspend fun setHideLyricExtraInfo(enabled: Boolean)
    suspend fun setLyricSourceMode(mode: Int)
    suspend fun setLyricSourcePriority(priority: String)
    suspend fun setLyricoPluginEnabled(id: String, enabled: Boolean)
    suspend fun setLyricMatchSaveDestination(destination: Int)
    suspend fun setLyricOffsetOverride(songKey: String, offsetMs: Long)
    suspend fun setLyricPageTranslation(enabled: Boolean)
    suspend fun setLyricPageKeepScreenOn(enabled: Boolean)
    suspend fun setAppleMusicLyricsWordLift(enabled: Boolean)
    suspend fun setAppleMusicLyricsSustainThresholdMs(thresholdMs: Int)
    suspend fun setAppleMusicLyricsSustainTailMode(mode: Int)
    suspend fun setLyricRainbowEnabled(enabled: Boolean)
    suspend fun setLyricSustainMotion(enabled: Boolean)
    suspend fun setLyricLineEndHoldMs(value: Int)
    suspend fun setLyricHdrHighlightEnabled(enabled: Boolean)
    suspend fun setLyricHdrBrightness(tenths: Int)
    suspend fun setLyricOpeningTemplate(template: String)
    suspend fun setLyricOpeningAsFallback(enabled: Boolean)
    suspend fun setLyricShareLongPressEnabled(enabled: Boolean)
    suspend fun setLyricPerspectiveEffect(enabled: Boolean)
    suspend fun setLyricPerspectiveYAngle(angle: Int)
    suspend fun setLyricShareCustomInfo(info: String)
    suspend fun setLyricShareExportFolderUri(uri: String)
    suspend fun setLyricShareUseLyricFont(enabled: Boolean)
    suspend fun setLyricFont(name: String, path: String)
    suspend fun clearLyricFont()
    suspend fun setLyricWesternFont(name: String, path: String)
    suspend fun clearLyricWesternFont()
    suspend fun setLyricCjkFont(name: String, path: String)
    suspend fun clearLyricCjkFont()
    suspend fun setGlobalFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String)
    suspend fun setLyricOriginalFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String)
    suspend fun setLyricTranslationFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String)
    suspend fun setLyricFontWeight(weight: Int)
    suspend fun setLyricFontScale(scale: Int)
    suspend fun setLyricSecondaryFontScale(scale: Int)
    suspend fun setLyricCompactPrimaryTextSize(sizeSp: Int)
    suspend fun setLyricCompactSecondaryTextSize(sizeSp: Int)
    suspend fun setLyricWidePrimaryTextSize(sizeSp: Int)
    suspend fun setLyricWideSecondaryTextSize(sizeSp: Int)
    suspend fun setLyricFontItalic(enabled: Boolean)
    suspend fun setLyricFontApplyToPage(enabled: Boolean)
    suspend fun setLyricFontApplyToDesktop(enabled: Boolean)
}

internal class LyricSettingsAccessImpl(private val context: Context) : LyricSettingsAccess {

    override val lyricSourceMode: Flow<Int> =
        context.dataStore.data.map { it[KEY_LYRIC_SOURCE_MODE] ?: LYRIC_SOURCE_AUTO }
    override val lyricSourcePriority: Flow<String> =
        context.dataStore.data.map {
            normalizeLyricSourcePriority(it[KEY_LYRIC_SOURCE_PRIORITY] ?: DEFAULT_LYRIC_SOURCE_PRIORITY)
        }
    override val lyricoPluginEnabledIds: Flow<Set<String>> =
        context.dataStore.data.map { preferences ->
            preferences[KEY_LYRICO_PLUGIN_ENABLED_IDS]
                ?.let(LyricoPluginManager::normalizeEnabledIds)
                ?: LyricoPluginManager.DEFAULT_ENABLED_SOURCE_IDS
        }
    override val lyricMatchSaveDestination: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_LYRIC_MATCH_SAVE_DESTINATION] ?: LYRIC_MATCH_SAVE_EMBEDDED)
                .coerceIn(LYRIC_MATCH_SAVE_EMBEDDED, LYRIC_MATCH_SAVE_SIDECAR_TTML)
        }
    override val ignoreLyricHeaderTags: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_IGNORE_LYRIC_HEADER_TAGS] ?: true }
    override val hideLyricExtraInfo: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_HIDE_LYRIC_EXTRA_INFO] ?: true }
    override val lyricLineBlacklist: Flow<List<String>> =
        context.dataStore.data.map { parseLyricLineBlacklist(it[KEY_LYRIC_LINE_BLACKLIST]) }
    override val lyricOffsetOverrides: Flow<Map<String, Long>> =
        context.dataStore.data.map { parseLyricOffsetOverrides(it[KEY_LYRIC_OFFSET_OVERRIDES]) }
    override val playerLyricTextAlign: Flow<Int> =
        context.dataStore.data.map { (it[KEY_PLAYER_LYRIC_TEXT_ALIGN] ?: PLAYER_LYRIC_ALIGN_LEFT).coerceIn(0, 2) }
    // Whether romaji / phonetic guides render BELOW the main lyric line (main → romaji → translation)
    // instead of above it. Default false = above.
    override val lyricPronunciationBelow: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_PRONUNCIATION_BELOW] ?: false }
    override val lyricInactiveOpacity: Flow<Int> =
        context.dataStore.data.map { (it[KEY_LYRIC_INACTIVE_OPACITY] ?: 24).coerceIn(5, 100) }
    override val lyricUnsungOpacity: Flow<Int> =
        context.dataStore.data.map { (it[KEY_LYRIC_UNSUNG_OPACITY] ?: 36).coerceIn(0, 100) }
    override val playerLyricFocusPosition: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_PLAYER_LYRIC_FOCUS_POSITION] ?: SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION)
                .coerceIn(0, SettingsManager.PLAYER_LYRIC_FOCUS_POSITION_MAX)
        }
    override val playerLyricBlockAlign: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_PLAYER_LYRIC_BLOCK_ALIGN] ?: SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP)
                .coerceIn(
                    SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP,
                    SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_MAIN
                )
        }
    override val playerLyricUnsungOpacity: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_PLAYER_LYRIC_UNSUNG_OPACITY] ?: SettingsManager.DEFAULT_PLAYER_LYRIC_UNSUNG_OPACITY)
                .coerceIn(0, SettingsManager.PLAYER_LYRIC_OPACITY_TENTHS_MAX)
        }
    override val playerLyricUnsungOpacityCustomized: Flow<Boolean> =
        context.dataStore.data.map { it.contains(KEY_PLAYER_LYRIC_UNSUNG_OPACITY) }
    // The player-side dimmed opacity stores tenths of a percent. While the key is unset it
    // adopts the shared percent-precision inactive opacity so existing users keep their level.
    override val playerLyricDimmedOpacity: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_PLAYER_LYRIC_DIMMED_OPACITY]
                ?: ((it[KEY_LYRIC_INACTIVE_OPACITY] ?: 24).coerceIn(0, 100) * 10))
                .coerceIn(0, SettingsManager.PLAYER_LYRIC_OPACITY_TENTHS_MAX)
        }
    override val playerLyricFauxWordTiming: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_PLAYER_LYRIC_FAUX_WORD_TIMING] ?: false }
    override val lyricPageTranslation: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_PAGE_TRANSLATION] ?: true }
    override val lyricPageKeepScreenOn: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_PAGE_KEEP_SCREEN_ON] ?: false }
    override val appleMusicLyricsWordLift: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_APPLE_MUSIC_LYRICS_WORD_LIFT] ?: true }
    override val appleMusicLyricsSustainThresholdMs: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS]
                ?: SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS)
                .coerceIn(
                    SettingsManager.MIN_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
                    SettingsManager.MAX_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS
                )
        }
    override val appleMusicLyricsSustainTailMode: Flow<Int> =
        context.dataStore.data.map {
            (it[KEY_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE]
                ?: SettingsManager.DEFAULT_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE)
                .coerceIn(
                    SettingsManager.APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_EXTENDED,
                    SettingsManager.APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_IMMEDIATE
                )
        }
    override val lyricRainbowEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_RAINBOW_ENABLED] ?: false }
    override val lyricSustainMotion: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_SUSTAIN_MOTION] ?: true }
    override val lyricLineEndHoldMs: Flow<Int> =
        context.dataStore.data.map {
            SettingsManager.normalizeLyricLineEndHoldMs(
                it[KEY_LYRIC_LINE_END_HOLD_MS] ?: SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS
            )
        }
    override val lyricHdrHighlightEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_HDR_HIGHLIGHT_ENABLED] ?: false }
    override val lyricHdrBrightness: Flow<Int> = context.dataStore.data.map {
        (it[SettingsManager.KEY_LYRIC_HDR_BRIGHTNESS] ?: SettingsManager.DEFAULT_LYRIC_HDR_BRIGHTNESS)
            .coerceIn(SettingsManager.LYRIC_HDR_BRIGHTNESS_MIN, SettingsManager.LYRIC_HDR_BRIGHTNESS_MAX)
    }
    override val lyricOpeningTemplate: Flow<String> =
        context.dataStore.data.map { it[KEY_LYRIC_OPENING_TEMPLATE] ?: "" }
    override val lyricOpeningAsFallback: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_OPENING_AS_FALLBACK] ?: false }
    override val lyricShareLongPressEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[KEY_LYRIC_SHARE_LONG_PRESS_ENABLED] ?: true }

    override val lyricShareCustomInfo: Flow<String> =
        context.dataStore.data.map { it[KEY_LYRIC_SHARE_CUSTOM_INFO] ?: "" }
    override val lyricShareExportFolderUri: Flow<String> =
        context.dataStore.data.map { it[KEY_LYRIC_SHARE_EXPORT_FOLDER_URI] ?: "" }

    override val lyricFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_FONT_NAME] ?: "" }
    override val lyricFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_FONT_PATH] ?: "" }
    override val lyricWesternFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_WESTERN_FONT_NAME] ?: "" }
    override val lyricWesternFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_WESTERN_FONT_PATH] ?: "" }
    override val lyricCjkFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_CJK_FONT_NAME] ?: "" }
    override val lyricCjkFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_CJK_FONT_PATH] ?: "" }
    override val globalWesternFontName: Flow<String> = context.dataStore.data.map { it[KEY_GLOBAL_WESTERN_FONT_NAME] ?: "" }
    override val globalWesternFontPath: Flow<String> = context.dataStore.data.map { it[KEY_GLOBAL_WESTERN_FONT_PATH] ?: "" }
    override val globalCjkFontName: Flow<String> = context.dataStore.data.map { it[KEY_GLOBAL_CJK_FONT_NAME] ?: "" }
    override val globalCjkFontPath: Flow<String> = context.dataStore.data.map { it[KEY_GLOBAL_CJK_FONT_PATH] ?: "" }
    override val lyricOriginalWesternFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_ORIGINAL_WESTERN_FONT_NAME] ?: "" }
    override val lyricOriginalWesternFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_ORIGINAL_WESTERN_FONT_PATH] ?: "" }
    override val lyricOriginalCjkFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_ORIGINAL_CJK_FONT_NAME] ?: "" }
    override val lyricOriginalCjkFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_ORIGINAL_CJK_FONT_PATH] ?: "" }
    override val lyricTranslationWesternFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_TRANSLATION_WESTERN_FONT_NAME] ?: "" }
    override val lyricTranslationWesternFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_TRANSLATION_WESTERN_FONT_PATH] ?: "" }
    override val lyricTranslationCjkFontName: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_TRANSLATION_CJK_FONT_NAME] ?: "" }
    override val lyricTranslationCjkFontPath: Flow<String> = context.dataStore.data.map { it[KEY_LYRIC_TRANSLATION_CJK_FONT_PATH] ?: "" }
    override val lyricFontWeight: Flow<Int> = context.dataStore.data.map { it[KEY_LYRIC_FONT_WEIGHT] ?: 800 }
    override val lyricFontScale: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_FONT_SCALE] ?: 100).coerceIn(LYRIC_FONT_SCALE_MIN, LYRIC_FONT_SCALE_ULTRA_WIDE_MAX)
    }
    override val lyricSecondaryFontScale: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_SECONDARY_FONT_SCALE] ?: 100).coerceIn(
            LYRIC_SECONDARY_FONT_SCALE_MIN,
            LYRIC_SECONDARY_FONT_SCALE_ULTRA_WIDE_MAX
        )
    }
    private val vocalStylePreferences = context.dataStore.data.onStart {
        withContext(Dispatchers.IO) {
            val current = context.dataStore.data.first()
            if (current[KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE] == null || current[KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE] == null) context.dataStore.edit { prefs ->
                val scale = (prefs[KEY_LYRIC_SECONDARY_FONT_SCALE] ?: 100) / 100f
                if (prefs[KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE] == null) {
                    prefs[KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE] = ((prefs[KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE]
                        ?: LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP) * scale).roundToInt().coerceIn(8, 96)
                }
                if (prefs[KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE] == null) {
                    prefs[KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE] = ((prefs[KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE]
                        ?: LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP) * scale).roundToInt().coerceIn(8, 96)
                }
            }
        }
    }
    override val lyricCompactBackgroundTextSize: Flow<Int> = vocalStylePreferences.map { (it[KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE] ?: LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP).coerceIn(8, 96) }
    override val lyricWideBackgroundTextSize: Flow<Int> = vocalStylePreferences.map { (it[KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE] ?: LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP).coerceIn(8, 96) }
    override val lyricPronunciationWordAligned: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_PRONUNCIATION_WORD_ALIGNED] ?: false }
    override suspend fun setLyricCompactBackgroundTextSize(sizeSp: Int) { context.dataStore.edit { it[KEY_LYRIC_COMPACT_BACKGROUND_TEXT_SIZE] = sizeSp.coerceIn(8, 96) } }
    override suspend fun setLyricWideBackgroundTextSize(sizeSp: Int) { context.dataStore.edit { it[KEY_LYRIC_WIDE_BACKGROUND_TEXT_SIZE] = sizeSp.coerceIn(8, 96) } }
    override suspend fun setLyricPronunciationWordAligned(enabled: Boolean) { context.dataStore.edit { it[KEY_LYRIC_PRONUNCIATION_WORD_ALIGNED] = enabled } }
    override val lyricCompactPrimaryTextSize: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_COMPACT_PRIMARY_TEXT_SIZE] ?: LYRIC_COMPACT_PRIMARY_TEXT_SIZE_DEFAULT_SP)
            .coerceIn(LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MIN_SP, LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MAX_SP)
    }
    override val lyricCompactSecondaryTextSize: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE] ?: LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP)
            .coerceIn(LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MIN_SP, LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MAX_SP)
    }
    override val lyricWidePrimaryTextSize: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_WIDE_PRIMARY_TEXT_SIZE] ?: LYRIC_WIDE_PRIMARY_TEXT_SIZE_DEFAULT_SP)
            .coerceIn(LYRIC_WIDE_PRIMARY_TEXT_SIZE_MIN_SP, LYRIC_WIDE_PRIMARY_TEXT_SIZE_MAX_SP)
    }
    override val lyricWideSecondaryTextSize: Flow<Int> = context.dataStore.data.map {
        (it[KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE] ?: LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP)
            .coerceIn(LYRIC_WIDE_SECONDARY_TEXT_SIZE_MIN_SP, LYRIC_WIDE_SECONDARY_TEXT_SIZE_MAX_SP)
    }
    override val lyricFontItalic: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_FONT_ITALIC] ?: false }
    override val lyricFontApplyToPage: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_FONT_APPLY_TO_PAGE] ?: true }
    override val lyricFontApplyToDesktop: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_FONT_APPLY_TO_DESKTOP] ?: true }
    override val lyricShareUseLyricFont: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_SHARE_USE_LYRIC_FONT] ?: true }
    override val lyricPerspectiveEffect: Flow<Boolean> = context.dataStore.data.map { it[KEY_LYRIC_PERSPECTIVE_EFFECT] ?: false }
    override val lyricPerspectiveYAngle: Flow<Int> = context.dataStore.data.map { it[KEY_LYRIC_PERSPECTIVE_Y_ANGLE] ?: 25 }

    override suspend fun setPlayerLyricTextAlign(align: Int) {
        context.dataStore.edit { it[KEY_PLAYER_LYRIC_TEXT_ALIGN] = align.coerceIn(0, 2) }
    }

    override suspend fun setLyricPronunciationBelow(below: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_PRONUNCIATION_BELOW] = below }
    }

    override suspend fun setLyricInactiveOpacity(percent: Int) {
        context.dataStore.edit { it[KEY_LYRIC_INACTIVE_OPACITY] = percent.coerceIn(5, 100) }
    }

    override suspend fun setLyricUnsungOpacity(percent: Int) {
        context.dataStore.edit { it[KEY_LYRIC_UNSUNG_OPACITY] = percent.coerceIn(0, 100) }
    }

    override suspend fun setPlayerLyricFocusPosition(position: Int) {
        context.dataStore.edit {
            it[KEY_PLAYER_LYRIC_FOCUS_POSITION] =
                position.coerceIn(0, SettingsManager.PLAYER_LYRIC_FOCUS_POSITION_MAX)
        }
    }

    override suspend fun setPlayerLyricBlockAlign(align: Int) {
        context.dataStore.edit {
            it[KEY_PLAYER_LYRIC_BLOCK_ALIGN] = align.coerceIn(
                SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP,
                SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_MAIN
            )
        }
    }

    override suspend fun setPlayerLyricUnsungOpacity(tenths: Int) {
        context.dataStore.edit {
            it[KEY_PLAYER_LYRIC_UNSUNG_OPACITY] =
                tenths.coerceIn(0, SettingsManager.PLAYER_LYRIC_OPACITY_TENTHS_MAX)
        }
    }

    override suspend fun setPlayerLyricDimmedOpacity(tenths: Int) {
        context.dataStore.edit {
            it[KEY_PLAYER_LYRIC_DIMMED_OPACITY] =
                tenths.coerceIn(0, SettingsManager.PLAYER_LYRIC_OPACITY_TENTHS_MAX)
        }
    }

    override suspend fun setPlayerLyricFauxWordTiming(enabled: Boolean) {
        context.dataStore.edit { it[KEY_PLAYER_LYRIC_FAUX_WORD_TIMING] = enabled }
    }

    override suspend fun setLyricLineBlacklist(lines: List<String>) {
        val normalized = normalizeLyricLineBlacklist(lines.asSequence())
        context.dataStore.edit { prefs ->
            if (normalized.isEmpty()) {
                prefs.remove(KEY_LYRIC_LINE_BLACKLIST)
            } else {
                prefs[KEY_LYRIC_LINE_BLACKLIST] = normalized.joinToString("\n")
            }
        }
    }

    override suspend fun setIgnoreLyricHeaderTags(enabled: Boolean) {
        context.dataStore.edit { it[KEY_IGNORE_LYRIC_HEADER_TAGS] = enabled }
    }

    override suspend fun setHideLyricExtraInfo(enabled: Boolean) {
        context.dataStore.edit { it[KEY_HIDE_LYRIC_EXTRA_INFO] = enabled }
    }

    override suspend fun setLyricMatchSaveDestination(destination: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_MATCH_SAVE_DESTINATION] =
                destination.coerceIn(LYRIC_MATCH_SAVE_EMBEDDED, LYRIC_MATCH_SAVE_SIDECAR_TTML)
        }
    }

    override suspend fun setLyricSourceMode(mode: Int) {
        context.dataStore.edit { it[KEY_LYRIC_SOURCE_MODE] = mode.coerceIn(LYRIC_SOURCE_AUTO, LYRIC_SOURCE_EMBEDDED) }
    }

    override suspend fun setLyricSourcePriority(priority: String) {
        context.dataStore.edit { it[KEY_LYRIC_SOURCE_PRIORITY] = normalizeLyricSourcePriority(priority) }
    }

    override suspend fun setLyricoPluginEnabled(id: String, enabled: Boolean) {
        val pluginId = id.trim()
        if (pluginId.isBlank()) return
        context.dataStore.edit { prefs ->
            val current = (prefs[KEY_LYRICO_PLUGIN_ENABLED_IDS]?.let(LyricoPluginManager::normalizeEnabledIds)
                ?: LyricoPluginManager.DEFAULT_ENABLED_SOURCE_IDS).toMutableSet()
            if (enabled) current += pluginId else current -= pluginId
            prefs[KEY_LYRICO_PLUGIN_ENABLED_IDS] = current.joinToString(",")
        }
    }

    override suspend fun setLyricOffsetOverride(songKey: String, offsetMs: Long) {
        val key = songKey.trim()
        if (key.isBlank()) return
        context.dataStore.edit { prefs ->
            val offsets = parseLyricOffsetOverrides(prefs[KEY_LYRIC_OFFSET_OVERRIDES]).toMutableMap()
            if (offsetMs == 0L) offsets.remove(key) else offsets[key] = offsetMs.coerceIn(-5000L, 5000L)
            prefs[KEY_LYRIC_OFFSET_OVERRIDES] = JSONObject(offsets.mapValues { it.value }).toString()
        }
    }

    override suspend fun setLyricPageTranslation(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_PAGE_TRANSLATION] = enabled }
    }

    override suspend fun setLyricPageKeepScreenOn(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_PAGE_KEEP_SCREEN_ON] = enabled }
    }

    override suspend fun setAppleMusicLyricsWordLift(enabled: Boolean) {
        context.dataStore.edit { it[KEY_APPLE_MUSIC_LYRICS_WORD_LIFT] = enabled }
    }

    override suspend fun setAppleMusicLyricsSustainThresholdMs(thresholdMs: Int) {
        context.dataStore.edit {
            it[KEY_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS] = thresholdMs.coerceIn(
                SettingsManager.MIN_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS,
                SettingsManager.MAX_APPLE_MUSIC_LYRICS_SUSTAIN_THRESHOLD_MS
            )
        }
    }

    override suspend fun setAppleMusicLyricsSustainTailMode(mode: Int) {
        context.dataStore.edit {
            it[KEY_APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_MODE] = mode.coerceIn(
                SettingsManager.APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_EXTENDED,
                SettingsManager.APPLE_MUSIC_LYRICS_SUSTAIN_TAIL_IMMEDIATE
            )
        }
    }

    override suspend fun setLyricRainbowEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_RAINBOW_ENABLED] = enabled }
    }

    override suspend fun setLyricSustainMotion(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_SUSTAIN_MOTION] = enabled }
    }

    override suspend fun setLyricLineEndHoldMs(value: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_LINE_END_HOLD_MS] = SettingsManager.normalizeLyricLineEndHoldMs(value)
        }
    }

    override suspend fun setLyricHdrHighlightEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_HDR_HIGHLIGHT_ENABLED] = enabled }
    }

    override suspend fun setLyricHdrBrightness(tenths: Int) {
        context.dataStore.edit {
            it[SettingsManager.KEY_LYRIC_HDR_BRIGHTNESS] =
                tenths.coerceIn(SettingsManager.LYRIC_HDR_BRIGHTNESS_MIN, SettingsManager.LYRIC_HDR_BRIGHTNESS_MAX)
        }
    }

    override suspend fun setLyricOpeningTemplate(template: String) {
        context.dataStore.edit { preferences ->
            val value = template.trim()
            if (value.isEmpty()) preferences.remove(KEY_LYRIC_OPENING_TEMPLATE)
            else preferences[KEY_LYRIC_OPENING_TEMPLATE] = value
        }
    }

    override suspend fun setLyricOpeningAsFallback(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_OPENING_AS_FALLBACK] = enabled }
    }

    override suspend fun setLyricShareLongPressEnabled(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_SHARE_LONG_PRESS_ENABLED] = enabled }
    }

    override suspend fun setLyricPerspectiveEffect(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_PERSPECTIVE_EFFECT] = enabled }
    }

    override suspend fun setLyricPerspectiveYAngle(angle: Int) {
        context.dataStore.edit { it[KEY_LYRIC_PERSPECTIVE_Y_ANGLE] = angle.coerceIn(0, 45) }
    }


    override suspend fun setLyricShareCustomInfo(info: String) {
        context.dataStore.edit {
            val trimmed = info.trim().removePrefix("@").trim()
            if (trimmed.isBlank()) {
                it.remove(KEY_LYRIC_SHARE_CUSTOM_INFO)
            } else {
                it[KEY_LYRIC_SHARE_CUSTOM_INFO] = trimmed
            }
        }
    }

    override suspend fun setLyricShareExportFolderUri(uri: String) {
        context.dataStore.edit { preferences ->
            val normalized = uri.trim()
            if (normalized.isBlank()) preferences.remove(KEY_LYRIC_SHARE_EXPORT_FOLDER_URI)
            else preferences[KEY_LYRIC_SHARE_EXPORT_FOLDER_URI] = normalized
        }
    }

    override suspend fun setLyricShareUseLyricFont(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_SHARE_USE_LYRIC_FONT] = enabled }
    }

    override suspend fun setLyricFont(name: String, path: String) {
        context.dataStore.edit {
            it[KEY_LYRIC_FONT_NAME] = name.ifBlank { context.getString(R.string.settings_default_custom_font_name) }
            it[KEY_LYRIC_FONT_PATH] = path
        }
    }

    override suspend fun clearLyricFont() {
        context.dataStore.edit {
            it.remove(KEY_LYRIC_FONT_NAME)
            it.remove(KEY_LYRIC_FONT_PATH)
        }
    }

    override suspend fun setLyricWesternFont(name: String, path: String) {
        context.dataStore.edit {
            it[KEY_LYRIC_WESTERN_FONT_NAME] = name.ifBlank { "Inter" }
            it[KEY_LYRIC_WESTERN_FONT_PATH] = path
        }
    }

    override suspend fun clearLyricWesternFont() {
        context.dataStore.edit {
            it.remove(KEY_LYRIC_WESTERN_FONT_NAME)
            it.remove(KEY_LYRIC_WESTERN_FONT_PATH)
        }
    }

    override suspend fun setLyricCjkFont(name: String, path: String) {
        context.dataStore.edit {
            it[KEY_LYRIC_CJK_FONT_NAME] = name.ifBlank { context.getString(R.string.settings_default_custom_font_name) }
            it[KEY_LYRIC_CJK_FONT_PATH] = path
        }
    }

    override suspend fun clearLyricCjkFont() {
        context.dataStore.edit {
            it.remove(KEY_LYRIC_CJK_FONT_NAME)
            it.remove(KEY_LYRIC_CJK_FONT_PATH)
        }
    }

    override suspend fun setGlobalFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String) {
        context.dataStore.edit {
            it[KEY_GLOBAL_WESTERN_FONT_NAME] = westernName
            it[KEY_GLOBAL_WESTERN_FONT_PATH] = westernPath
            it[KEY_GLOBAL_CJK_FONT_NAME] = cjkName
            it[KEY_GLOBAL_CJK_FONT_PATH] = cjkPath
        }
    }

    override suspend fun setLyricOriginalFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String) {
        context.dataStore.edit {
            it[KEY_LYRIC_ORIGINAL_WESTERN_FONT_NAME] = westernName
            it[KEY_LYRIC_ORIGINAL_WESTERN_FONT_PATH] = westernPath
            it[KEY_LYRIC_ORIGINAL_CJK_FONT_NAME] = cjkName
            it[KEY_LYRIC_ORIGINAL_CJK_FONT_PATH] = cjkPath
        }
    }

    override suspend fun setLyricTranslationFont(westernName: String, westernPath: String, cjkName: String, cjkPath: String) {
        context.dataStore.edit {
            it[KEY_LYRIC_TRANSLATION_WESTERN_FONT_NAME] = westernName
            it[KEY_LYRIC_TRANSLATION_WESTERN_FONT_PATH] = westernPath
            it[KEY_LYRIC_TRANSLATION_CJK_FONT_NAME] = cjkName
            it[KEY_LYRIC_TRANSLATION_CJK_FONT_PATH] = cjkPath
        }
    }

    override suspend fun setLyricFontWeight(weight: Int) {
        context.dataStore.edit { it[KEY_LYRIC_FONT_WEIGHT] = weight.coerceIn(100, 900) }
    }

    override suspend fun setLyricFontScale(scale: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_FONT_SCALE] = scale.coerceIn(LYRIC_FONT_SCALE_MIN, LYRIC_FONT_SCALE_ULTRA_WIDE_MAX)
        }
    }

    override suspend fun setLyricSecondaryFontScale(scale: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_SECONDARY_FONT_SCALE] =
                scale.coerceIn(LYRIC_SECONDARY_FONT_SCALE_MIN, LYRIC_SECONDARY_FONT_SCALE_ULTRA_WIDE_MAX)
        }
    }

    override suspend fun setLyricCompactPrimaryTextSize(sizeSp: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_COMPACT_PRIMARY_TEXT_SIZE] =
                sizeSp.coerceIn(LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MIN_SP, LYRIC_COMPACT_PRIMARY_TEXT_SIZE_MAX_SP)
        }
    }

    override suspend fun setLyricCompactSecondaryTextSize(sizeSp: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_COMPACT_SECONDARY_TEXT_SIZE] =
                sizeSp.coerceIn(LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MIN_SP, LYRIC_COMPACT_SECONDARY_TEXT_SIZE_MAX_SP)
        }
    }

    override suspend fun setLyricWidePrimaryTextSize(sizeSp: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_WIDE_PRIMARY_TEXT_SIZE] =
                sizeSp.coerceIn(LYRIC_WIDE_PRIMARY_TEXT_SIZE_MIN_SP, LYRIC_WIDE_PRIMARY_TEXT_SIZE_MAX_SP)
        }
    }

    override suspend fun setLyricWideSecondaryTextSize(sizeSp: Int) {
        context.dataStore.edit {
            it[KEY_LYRIC_WIDE_SECONDARY_TEXT_SIZE] =
                sizeSp.coerceIn(LYRIC_WIDE_SECONDARY_TEXT_SIZE_MIN_SP, LYRIC_WIDE_SECONDARY_TEXT_SIZE_MAX_SP)
        }
    }

    override suspend fun setLyricFontItalic(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_FONT_ITALIC] = enabled }
    }

    override suspend fun setLyricFontApplyToPage(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_FONT_APPLY_TO_PAGE] = enabled }
    }

    override suspend fun setLyricFontApplyToDesktop(enabled: Boolean) {
        context.dataStore.edit { it[KEY_LYRIC_FONT_APPLY_TO_DESKTOP] = enabled }
    }

    private fun parseLyricOffsetOverrides(json: String?): Map<String, Long> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(json)
            root.keys().asSequence()
                .mapNotNull { key ->
                    val value = root.optLong(key, Long.MIN_VALUE)
                        .takeIf { it != Long.MIN_VALUE && it != 0L }
                        ?.coerceIn(-5000L, 5000L)
                    value?.let { key to it }
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    private fun parseLyricLineBlacklist(raw: String?): List<String> =
        normalizeLyricLineBlacklist(raw.orEmpty().lineSequence())

    private fun normalizeLyricLineBlacklist(lines: Sequence<String>): List<String> =
        lines
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()
}
