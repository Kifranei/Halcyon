package com.ella.music.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.ella.music.resetPlatformApplicationLocale
import com.ella.music.syncPlatformApplicationLocale
import com.ella.music.R
import com.ella.music.data.BottomBarStyle
import com.ella.music.data.ActionMenuIds
import com.ella.music.data.SettingsManager
import com.ella.music.player.PlaybackWidgetUpdater
import com.ella.music.ui.player.WaveformProgressTuning
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerEntriesPreference
import com.ella.music.ui.components.EllaSpinnerPreference

internal const val APPEARANCE_PAGE_HUB = "hub"
internal const val APPEARANCE_PAGE_THEME = "theme"
internal const val APPEARANCE_PAGE_SYSTEM_BARS = "system_bars"
internal const val APPEARANCE_PAGE_WALLPAPER = "wallpaper"
internal const val APPEARANCE_PAGE_PLAYER = "player"
internal const val APPEARANCE_PAGE_LIST = "list"
internal const val APPEARANCE_PAGE_PLAYER_ACTION_MENU = "player_action_menu"
internal const val APPEARANCE_PAGE_LIST_ACTION_MENU = "list_action_menu"
internal const val APPEARANCE_PAGE_SONG_INFO_LAYOUT = "song_info_layout"
internal const val APPEARANCE_PAGE_QUEUE_TOOLBAR = "queue_toolbar"

/**
 * Maps a settings-search highlight key onto an appearance tertiary page.
 * Xiaomi Settings uses `:settings:fragment_args_key` the same way: the key
 * identifies one preference, then the host fragment is opened and that row is
 * scrolled/flashed — not the parent category hub.
 */
internal fun appearanceSubpageForHighlight(highlight: String?): String {
    return when (highlight.orEmpty()) {
        "", "appearance", "theme_mode", "monet_color", "player_bg_theme", "top_bar_blur_style", "app_icon",
        "font_scale", "display_scale", "widget_safe", "desktop_shortcuts" -> APPEARANCE_PAGE_THEME

        "system_bars", "system_bars_reserve_space", "startup_poster", "player_system_bars",
        "player_landscape_hide_system_bars" -> APPEARANCE_PAGE_SYSTEM_BARS

        "wallpaper", "app_now_playing_flow_background", "bg_effect_version",
        "beautiful_lyrics", "player_dynamic_flow", "apple_flow_speed",
        "beautiful_lyrics_speed", "beautiful_lyrics_blur", "beautiful_lyrics_brightness",
        "player_background", "player_background_image", "player_background_opacity",
        "player_background_dim" ->
            APPEARANCE_PAGE_WALLPAPER

        "auto_show_search_keyboard", "search_reopen_behavior", "search_click_playback_mode",
        "playlist_show_rating_filter", "library_show_rating_filter", "list_quality_display",
        "song_rating_display_stars", "mini_player_long_press", "category_grid", "sort_menu_style",
        "list_action", "list_action_menu", "song_info_layout", "queue_toolbar",
        "exclude_search_results_from_playlist", "open_player_on_play", "play_next_in_lists",
        "remove_from_playlist" -> APPEARANCE_PAGE_LIST

        "player_action_menu", "player_vertical_actions" -> APPEARANCE_PAGE_PLAYER_ACTION_MENU
        "player_show_total_duration", "player_show_song_annotation", "sleep_timer_queue", "player_tap_seek",
        "transport_button_outlines", "player_quality_chip_outline", "player_immersive", "player_page",
        "player_apple_music_immersive_cover", "apple_music_use_apple_favorite",
        "player_title_position", "player_landscape", "player_cover_content_color",
        "player_favorite_heart_pink", "player_cover_swipe", "hi_res_logo" -> APPEARANCE_PAGE_PLAYER

        else -> APPEARANCE_PAGE_THEME
    }
}

@Composable
internal fun SettingsAppearanceSection(
    highlightKey: String? = null,
    page: String = APPEARANCE_PAGE_HUB,
    onNavigateToBottomNavigationSettings: () -> Unit = {},
    onNavigateToPlayerShortcutSettings: (String) -> Unit = {},
    onNavigateToAppearancePage: (String) -> Unit = {},
    onNavigateBack: () -> Unit = {},
    onNavigateToLyricFont: () -> Unit = {},
    onNavigateToHomeDisplay: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val playerActionMenuLayout by settingsManager.playerActionMenuLayout.collectCachedAsState("playerActionMenuLayout", "")
    val listActionMenuLayout by settingsManager.listActionMenuLayout.collectCachedAsState("listActionMenuLayout", "")
    val songInfoLayout by settingsManager.songInfoLayout.collectCachedAsState("songInfoLayout", "")
    val queueToolbarLayout by settingsManager.queueToolbarLayout.collectCachedAsState("queueToolbarLayout", "")
    var showListActionMenuSheet by remember { mutableStateOf(false) }
    var showSongInfoLayoutSheet by remember { mutableStateOf(false) }
    var showQueueToolbarSheet by remember { mutableStateOf(false) }
    var showPlayerActionMenuSheet by remember { mutableStateOf(false) }

    if (page == APPEARANCE_PAGE_PLAYER_ACTION_MENU) {
        SettingsCardGroup {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_shortcut_items) {
            ArrowPreference(
                title = stringResource(R.string.settings_player_shortcut_items),
                summary = stringResource(R.string.settings_player_shortcut_items_summary),
                onClick = { onNavigateToPlayerShortcutSettings("non_immersive") }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "player_action_menu" || highlightKey == "player_vertical_actions") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_vertical_actions) {
                ArrowPreference(
                    title = stringResource(R.string.settings_player_vertical_actions),
                    summary = stringResource(R.string.settings_action_menu_summary),
                    onClick = { showPlayerActionMenuSheet = true }
                )
                } // search-anchor:end

            }
        }
        ActionMenuReorderableSheet(
            show = showPlayerActionMenuSheet,
            title = stringResource(R.string.settings_player_vertical_actions),
            subtitle = stringResource(R.string.settings_action_menu_summary),
            savedLayout = playerActionMenuLayout,
            defaultOrder = ActionMenuIds.playerActionMenuDefaults,
            onDismissRequest = { showPlayerActionMenuSheet = false },
            onSave = { value ->
                scope.launch {
                    settingsManager.setPlayerActionMenuLayout(value)
                    showPlayerActionMenuSheet = false
                }
            }
        )
        return
    }
    if (page == APPEARANCE_PAGE_LIST_ACTION_MENU) {
        ActionMenuReorderableSheet(
            show = true,
            title = stringResource(R.string.settings_list_action_menu),
            subtitle = stringResource(R.string.settings_action_menu_summary),
            savedLayout = listActionMenuLayout,
            defaultOrder = ActionMenuIds.listDefaults,
            onDismissRequest = onNavigateBack,
            onSave = { value ->
                scope.launch {
                    settingsManager.setListActionMenuLayout(value)
                    onNavigateBack()
                }
            }
        )
        return
    }
    if (page == APPEARANCE_PAGE_SONG_INFO_LAYOUT) {
        ActionMenuReorderableSheet(
            show = true,
            title = stringResource(R.string.settings_song_info_layout),
            subtitle = stringResource(R.string.settings_action_menu_summary),
            savedLayout = songInfoLayout,
            defaultOrder = ActionMenuIds.songInfoDefaults,
            onDismissRequest = onNavigateBack,
            onSave = { value ->
                scope.launch {
                    settingsManager.setSongInfoLayout(value)
                    onNavigateBack()
                }
            }
        )
        return
    }
    if (page == APPEARANCE_PAGE_QUEUE_TOOLBAR) {
        ActionMenuReorderableSheet(
            show = true,
            title = stringResource(R.string.settings_queue_toolbar_layout),
            subtitle = stringResource(R.string.settings_action_menu_summary),
            savedLayout = queueToolbarLayout,
            defaultOrder = ActionMenuIds.queueToolbarDefaults,
            onDismissRequest = onNavigateBack,
            onSave = { value ->
                scope.launch {
                    settingsManager.setQueueToolbarLayout(value)
                    onNavigateBack()
                }
            }
        )
        return
    }

    val themeMode by settingsManager.themeMode.collectCachedAsState("themeMode", 0)
    val topBarBlurStyle by settingsManager.topBarBlurStyle.collectCachedAsState("topBarBlurStyle", SettingsManager.TOP_BAR_BLUR_PROGRESSIVE)
    val appLanguage by settingsManager.appLanguage.collectCachedAsState("appLanguage", SettingsManager.APP_LANGUAGE_SYSTEM)
    val appFontScalePercent by settingsManager.appFontScalePercent.collectCachedAsState(
        "appFontScalePercent",
        SettingsManager.DEFAULT_APP_FONT_SCALE_PERCENT
    )
    val appDisplayScalePercent by settingsManager.appDisplayScalePercent.collectCachedAsState(
        "appDisplayScalePercent",
        SettingsManager.DEFAULT_APP_DISPLAY_SCALE_PERCENT
    )
    val appIconStyle by settingsManager.appIconStyle.collectCachedAsState(
        "appIconStyle",
        SettingsManager.APP_ICON_STYLE_DEFAULT
    )
    val recentsIconFollowsSystemTheme by settingsManager.recentsIconFollowsSystemTheme.collectCachedAsState(
        "recentsIconFollowsSystemTheme", SettingsManager.DEFAULT_RECENTS_ICON_FOLLOWS_SYSTEM_THEME
    )
    val widgetSafeLayout by settingsManager.widgetSafeLayout.collectCachedAsState("widgetSafeLayout", false)
    val bottomBarStyle by settingsManager.bottomBarStyle.collectCachedAsState(
        "bottomBarStyle",
        BottomBarStyle.Floating
    )
    val systemBarsMode by settingsManager.systemBarsMode.collectCachedAsState(
        "systemBarsMode",
        SettingsManager.SYSTEM_BARS_MODE_SHOW_BOTH
    )
    val hideLandscapeBars by settingsManager.playerLandscapeHideSystemBars.collectCachedAsState(
        "playerLandscapeHideSystemBars",
        false
    )
    val playerSystemBarsMode by settingsManager.playerSystemBarsMode.collectCachedAsState(
        "playerSystemBarsMode",
        SettingsManager.DEFAULT_PLAYER_SYSTEM_BARS_MODE
    )
    val systemBarsReserveSpace by settingsManager.systemBarsReserveSpace.collectCachedAsState(
        "systemBarsReserveSpace",
        SettingsManager.DEFAULT_SYSTEM_BARS_RESERVE_SPACE
    )
    val startupPosterEnabled by settingsManager.startupPosterEnabled.collectCachedAsState("startupPosterEnabled", false)
    val startupPosterUri by settingsManager.startupPosterUri.collectCachedAsState("startupPosterUri", "")
    val startupPosterDurationMs by settingsManager.startupPosterDurationMs.collectCachedAsState(
        "startupPosterDurationMs",
        SettingsManager.DEFAULT_STARTUP_POSTER_DURATION_MS
    )
    val appWallpaperEnabled by settingsManager.appWallpaperEnabled.collectCachedAsState("appWallpaperEnabled", false)
    val appWallpaperUri by settingsManager.appWallpaperUri.collectCachedAsState("appWallpaperUri", "")
    val appWallpaperOpacity by settingsManager.appWallpaperOpacity.collectCachedAsState("appWallpaperOpacity", 100)
    val appWallpaperDim by settingsManager.appWallpaperDim.collectCachedAsState("appWallpaperDim", 30)
    val appWallpaperContentOverlay by settingsManager.appWallpaperContentOverlay.collectCachedAsState(
        "appWallpaperContentOverlay",
        24
    )
    val appNowPlayingFlowBackground by settingsManager.appNowPlayingFlowBackground.collectCachedAsState(
        "appNowPlayingFlowBackground",
        true
    )
    val bgEffectVersion by settingsManager.bgEffectVersion.collectCachedAsState("bgEffectVersion", settingsManager.defaultBgEffectVersion)
    val playerBackgroundEnabled by settingsManager.playerBackgroundEnabled.collectCachedAsState("playerBackgroundEnabled", false)
    val playerBackgroundUri by settingsManager.playerBackgroundUri.collectCachedAsState("playerBackgroundUri", "")
    val playerBackgroundOpacity by settingsManager.playerBackgroundOpacity.collectCachedAsState(
        "playerBackgroundOpacity",
        100
    )
    val playerBackgroundDim by settingsManager.playerBackgroundDim.collectCachedAsState("playerBackgroundDim", 26)
    val beautifulLyricsBackground by settingsManager.playerBeautifulLyricsBackground.collectCachedAsState("beautifulLyricsBackground", false)
    val playerDynamicFlowEnabled by settingsManager.playerDynamicFlowEnabled.collectCachedAsState(
        "playerDynamicFlowEnabled",
        SettingsManager.DEFAULT_PLAYER_DYNAMIC_FLOW_ENABLED
    )
    val playerAppleFlowSpeed by settingsManager.playerAppleFlowSpeed.collectCachedAsState(
        "playerAppleFlowSpeed",
        SettingsManager.DEFAULT_PLAYER_APPLE_FLOW_SPEED
    )
    val beautifulLyricsSpeed by settingsManager.playerBeautifulLyricsSpeed.collectCachedAsState("beautifulLyricsSpeed", 25)
    val beautifulLyricsBlur by settingsManager.playerBeautifulLyricsBlur.collectCachedAsState("beautifulLyricsBlur", 32)
    val beautifulLyricsBrightness by settingsManager.playerBeautifulLyricsBrightness.collectCachedAsState(
        "beautifulLyricsBrightness",
        70
    )
    val dynamicCoverEnabled by settingsManager.dynamicCoverEnabled.collectCachedAsState("dynamicCoverEnabled", false)
    val musicVideoSyncEnabled by settingsManager.musicVideoSyncEnabled.collectCachedAsState(
        "musicVideoSyncEnabled",
        SettingsManager.DEFAULT_MUSIC_VIDEO_SYNC_ENABLED
    )
    val musicVideoCaptureSubtitles by settingsManager.musicVideoCaptureSubtitles.collectCachedAsState("musicVideoCaptureSubtitles", false)
    val musicVideoStretchEnabled by settingsManager.musicVideoStretchEnabled.collectCachedAsState(
        "musicVideoStretchEnabled",
        SettingsManager.DEFAULT_MUSIC_VIDEO_STRETCH_ENABLED
    )
    val musicVideoOrientation by settingsManager.musicVideoOrientation.collectCachedAsState(
        "musicVideoOrientation",
        SettingsManager.DEFAULT_MUSIC_VIDEO_ORIENTATION
    )
    val showLocalMusicVideoInLists by settingsManager.showLocalMusicVideoInLists.collectCachedAsState("showLocalMusicVideoInLists", true)
    val showOnlineMusicVideoInLists by settingsManager.showOnlineMusicVideoInLists.collectCachedAsState("showOnlineMusicVideoInLists", true)
    val dynamicCoverCustomFolders by settingsManager.dynamicCoverCustomFoldersRaw.collectCachedAsState(
        "dynamicCoverCustomFolders",
        ""
    )
    val musicVideoCustomFolders by settingsManager.musicVideoCustomFoldersRaw.collectCachedAsState(
        "musicVideoCustomFolders",
        ""
    )
    val hiResLogoEnabled by settingsManager.hiResLogoEnabled.collectCachedAsState("hiResLogoEnabled", false)
    val hiResLogoUri by settingsManager.hiResLogoUri.collectCachedAsState("hiResLogoUri", "")
    val playerCenterTitle by settingsManager.playerCenterTitle.collectCachedAsState("playerCenterTitle", false)
    val playerImmersiveCover by settingsManager.playerImmersiveCover.collectCachedAsState("playerImmersiveCover", true)
    val appleMusicPlayerImmersiveCover by settingsManager.appleMusicPlayerImmersiveCover.collectCachedAsState(
        "appleMusicPlayerImmersiveCover",
        false
    )
    val appleMusicUseAppleFavorite by settingsManager.appleMusicUseAppleFavorite.collectCachedAsState(
        "appleMusicUseAppleFavorite",
        true
    )
    val playerFavoriteHeartPink by settingsManager.playerFavoriteHeartPink.collectCachedAsState(
        "playerFavoriteHeartPink",
        false
    )
    val playerCoverContentColor by settingsManager.playerCoverContentColor.collectCachedAsState("playerCoverContentColor", false)
    val transportButtonOutlines by settingsManager.transportButtonOutlines.collectCachedAsState(
        "transportButtonOutlines",
        SettingsManager.DEFAULT_TRANSPORT_BUTTON_OUTLINES
    )
    val playerQualityChipOutline by settingsManager.playerQualityChipOutline.collectCachedAsState(
        "playerQualityChipOutline",
        SettingsManager.DEFAULT_PLAYER_QUALITY_CHIP_OUTLINE
    )
    val playerTapSeekEnabled by settingsManager.playerTapSeekEnabled.collectCachedAsState("playerTapSeekEnabled", true)
    val playerProgressInfoPriority by settingsManager.playerProgressInfoPriority.collectCachedAsState(
        "playerProgressInfoPriority",
        SettingsManager.DEFAULT_PLAYER_PROGRESS_INFO_PRIORITY
    )
    val playerProgressLongPressCycle by settingsManager.playerProgressLongPressCycle.collectCachedAsState("playerProgressLongPressCycle", false)
    val playerProgressInfoSeparated by settingsManager.playerProgressInfoSeparated.collectCachedAsState("playerProgressInfoSeparated", false)
    val playerProgressStyle by settingsManager.playerProgressStyle.collectCachedAsState(
        "playerProgressStyle",
        SettingsManager.DEFAULT_PLAYER_PROGRESS_STYLE
    )
    val playerWaveformScaleAnimation by settingsManager.playerWaveformScaleAnimation.collectCachedAsState(
        "playerWaveformScaleAnimation",
        SettingsManager.DEFAULT_PLAYER_WAVEFORM_SCALE_ANIMATION
    )
    val playerWaveformDensity by settingsManager.playerWaveformDensity.collectCachedAsState(
        "playerWaveformDensity",
        SettingsManager.DEFAULT_PLAYER_WAVEFORM_DENSITY
    )
    val playerWaveformPeakHeight by settingsManager.playerWaveformPeakHeight.collectCachedAsState(
        "playerWaveformPeakHeight",
        SettingsManager.DEFAULT_PLAYER_WAVEFORM_PEAK_HEIGHT
    )
    val audioVisualizerHeight by settingsManager.audioVisualizerHeight.collectCachedAsState(
        "audioVisualizerHeight",
        SettingsManager.DEFAULT_AUDIO_VISUALIZER_HEIGHT
    )
    val playerShowTotalDuration by settingsManager.playerShowTotalDuration.collectCachedAsState(
        "playerShowTotalDuration",
        SettingsManager.DEFAULT_PLAYER_SHOW_TOTAL_DURATION
    )
    val playerShowSongAnnotation by settingsManager.playerShowSongAnnotation.collectCachedAsState("playerShowSongAnnotation", true)
    val sleepTimerShowQueue by settingsManager.sleepTimerShowQueue.collectCachedAsState("sleepTimerShowQueue", true)
    val playerCoverSwipeEnabled by settingsManager.playerCoverSwipeEnabled.collectCachedAsState("playerCoverSwipeEnabled", true)
    val playerCoverLongPressPreviewEnabled by settingsManager.playerCoverLongPressPreviewEnabled.collectCachedAsState("playerCoverLongPressPreviewEnabled", true)
    val playerTitlePosition by settingsManager.playerTitlePosition.collectCachedAsState(
        "playerTitlePosition",
        SettingsManager.PLAYER_TITLE_POSITION_BELOW_COVER
    )
    val playerPageStyle by settingsManager.playerPageStyle.collectCachedAsState(
        "playerPageStyle",
        SettingsManager.DEFAULT_PLAYER_PAGE_STYLE
    )
    val playerLandscapeStyle by settingsManager.playerLandscapeStyle.collectCachedAsState(
        "playerLandscapeStyle",
        SettingsManager.DEFAULT_PLAYER_LANDSCAPE_STYLE
    )
    val playerClockColor by settingsManager.playerClockColor.collectCachedAsState("playerClockColor", SettingsManager.DEFAULT_PLAYER_CLOCK_COLOR)
    val playlistSpecialEntriesVisible by settingsManager.playlistSpecialEntriesVisible.collectCachedAsState("playlistSpecialEntriesVisible", false)
    val showPlayNextInLists by settingsManager.showPlayNextInLists.collectCachedAsState("showPlayNextInLists", false)
    val listQualityDisplayMode by settingsManager.listQualityDisplayMode.collectCachedAsState(
        "listQualityDisplayMode",
        SettingsManager.LIST_QUALITY_DISPLAY_TABLET
    )
    val librarySongTitleMarquee by settingsManager.librarySongTitleMarquee.collectCachedAsState("librarySongTitleMarquee", true)
    val showRemoveFromPlaylistButton by settingsManager.showRemoveFromPlaylistButton.collectCachedAsState("showRemoveFromPlaylistButton", true)
    val excludeSearchResultsFromPlaylist by settingsManager.excludeSearchResultsFromPlaylist.collectCachedAsState("excludeSearchResultsFromPlaylist", false)
    val queueRememberScrollPosition by settingsManager.queueRememberScrollPosition.collectCachedAsState("queueRememberScrollPosition", false)
    val searchClickPlaybackMode by settingsManager.searchClickPlaybackMode.collectCachedAsState(
        "searchClickPlaybackMode",
        SettingsManager.DEFAULT_SEARCH_CLICK_PLAYBACK_MODE
    )
    val playlistShowRatingFilter by settingsManager.playlistShowRatingFilter.collectCachedAsState("playlistShowRatingFilter", false)
    val playlistShowFavoriteFilter by settingsManager.playlistShowFavoriteFilter.collectCachedAsState("playlistShowFavoriteFilter", false)
    val libraryShowRatingFilter by settingsManager.libraryShowRatingFilter.collectCachedAsState("libraryShowRatingFilter", true)
    val songRatingDisplayMode by settingsManager.songRatingDisplayMode.collectCachedAsState(
        "songRatingDisplayMode",
        SettingsManager.SONG_RATING_DISPLAY_STAR_NUMBER
    )
    val autoShowSearchKeyboard by settingsManager.autoShowSearchKeyboard.collectCachedAsState("autoShowSearchKeyboard", true)
    val searchReopenBehavior by settingsManager.searchReopenBehavior.collectCachedAsState(
        "searchReopenBehavior",
        SettingsManager.DEFAULT_SEARCH_REOPEN_BEHAVIOR
    )
    val openPlayerOnPlay by settingsManager.openPlayerOnPlay.collectCachedAsState("openPlayerOnPlay", false)
    val openPlayerFromNotification by settingsManager.openPlayerFromNotification.collectCachedAsState(
        "openPlayerFromNotification",
        false
    )
    val miniPlayerLongPressSource by settingsManager.miniPlayerLongPressSource.collectCachedAsState("miniPlayerLongPressSource", false)
    val categoryGridColumns by settingsManager.categoryGridColumns.collectCachedAsState("categoryGridColumns", 2)
    val librarySongGridColumnsPhone by settingsManager.librarySongGridColumnsPhone.collectCachedAsState(
        "librarySongGridColumnsPhone",
        2
    )
    val librarySongGridColumnsTablet by settingsManager.librarySongGridColumnsTablet.collectCachedAsState(
        "librarySongGridColumnsTablet",
        3
    )
    val sortMenuStyle by settingsManager.sortMenuStyle.collectCachedAsState(
        "sortMenuStyle",
        SettingsManager.SORT_MENU_STYLE_DROPDOWN
    )
    val playerBgTheme by settingsManager.playerBackgroundTheme.collectCachedAsState(
        "playerBgTheme",
        SettingsManager.PLAYER_BG_THEME_DARK
    )
    val beautifulLyricsBackgroundLabels = listOf(
        stringResource(R.string.settings_beautiful_lyrics_background_static),
        stringResource(R.string.settings_beautiful_lyrics_background_dynamic)
    )
    val beautifulLyricsBackgroundEntries = remember(beautifulLyricsBackgroundLabels) {
        beautifulLyricsBackgroundLabels.map { DropdownItem(title = it) }
    }
    val selectedBeautifulLyricsBackground = if (beautifulLyricsBackground) 1 else 0
    val playerTitlePositionLabels = listOf(
        stringResource(R.string.settings_player_title_position_below_cover),
        stringResource(R.string.settings_player_title_position_above_cover)
    )
    val selectedPlayerTitlePosition = playerTitlePosition.coerceIn(playerTitlePositionLabels.indices)
    val playerTitlePositionEntries = remember(playerTitlePositionLabels) {
        playerTitlePositionLabels.map { DropdownItem(title = it) }
    }
    val favoriteHeartColorLabels = listOf(
        stringResource(R.string.settings_player_favorite_heart_color_monochrome),
        stringResource(R.string.settings_player_favorite_heart_color_pink)
    )
    val favoriteHeartColorEntries = remember(favoriteHeartColorLabels) {
        favoriteHeartColorLabels.map { DropdownItem(title = it) }
    }
    val searchReopenBehaviorLabels = listOf(
        stringResource(R.string.settings_search_reopen_select),
        stringResource(R.string.settings_search_reopen_clear),
        stringResource(R.string.settings_search_reopen_keep)
    )
    val searchReopenBehaviorEntries = remember(searchReopenBehaviorLabels) {
        searchReopenBehaviorLabels.map { DropdownItem(title = it) }
    }
    val selectedSearchReopenBehavior = SettingsManager.normalizeSearchReopenBehavior(searchReopenBehavior)
        .coerceIn(searchReopenBehaviorLabels.indices)
    val searchClickPlaybackLabels = listOf(
        stringResource(R.string.settings_search_click_insert_next),
        stringResource(R.string.settings_search_click_append),
        stringResource(R.string.settings_search_click_replace)
    )
    val searchClickPlaybackEntries = remember(searchClickPlaybackLabels) {
        searchClickPlaybackLabels.map { DropdownItem(title = it) }
    }
    val selectedSearchClickPlaybackMode = SettingsManager
        .normalizeSearchClickPlaybackMode(searchClickPlaybackMode)
        .coerceIn(searchClickPlaybackLabels.indices)
    val playerPageStyleOptions = listOf(
        SettingsManager.PLAYER_PAGE_STYLE_HALCYON to
            stringResource(R.string.settings_player_page_style_halcyon),
        SettingsManager.PLAYER_PAGE_STYLE_APPLE_MUSIC to
            stringResource(R.string.settings_player_page_style_apple_music),
        SettingsManager.PLAYER_PAGE_STYLE_IMMERSIVE_LYRICS to
            stringResource(R.string.settings_player_page_style_immersive_lyrics),
        SettingsManager.PLAYER_PAGE_STYLE_VINYL_TURNTABLE to
            stringResource(R.string.settings_player_page_style_vinyl_turntable),
        SettingsManager.PLAYER_PAGE_STYLE_FAN_CARDS to
            stringResource(R.string.settings_player_page_style_fan_cards),
        SettingsManager.PLAYER_PAGE_STYLE_CINEMASCOPE to
            stringResource(R.string.settings_player_page_style_cinemascope),
        SettingsManager.PLAYER_PAGE_STYLE_SIGNAL to
            stringResource(R.string.settings_player_page_style_signal),
        SettingsManager.PLAYER_PAGE_STYLE_EDITORIAL to
            stringResource(R.string.settings_player_page_style_editorial)
    )
    val selectedPlayerPageStyle = playerPageStyleOptions
        .indexOfFirst { (style, _) -> style == playerPageStyle }
        .takeIf { it >= 0 }
        ?: 0
    val playerPageStyleEntries = remember(playerPageStyleOptions) {
        playerPageStyleOptions.map { (_, label) -> DropdownItem(title = label) }
    }
    val playerLandscapeStyleOptions = listOf(
        SettingsManager.PLAYER_LANDSCAPE_STYLE_WIDE to
            stringResource(R.string.settings_player_landscape_style_wide),
        SettingsManager.PLAYER_LANDSCAPE_STYLE_COVER_FLOW to
            stringResource(R.string.settings_player_landscape_style_cover_flow),
        SettingsManager.PLAYER_LANDSCAPE_STYLE_MUSIC_VIDEO to
            stringResource(R.string.settings_player_landscape_style_music_video),
        SettingsManager.PLAYER_LANDSCAPE_STYLE_CLASSIC_SPLIT to
            stringResource(R.string.settings_player_landscape_style_classic_split),
        SettingsManager.PLAYER_LANDSCAPE_STYLE_COVER_CLOCK to
            stringResource(R.string.settings_player_landscape_style_cover_clock)
    )
    val bgEffectOsOffLabel = stringResource(R.string.bg_effect_os_off)
    val bgEffectOptions = remember(bgEffectOsOffLabel) {
        listOf(
            SettingsManager.BG_EFFECT_OS1 to bgEffectOsOffLabel,
            SettingsManager.BG_EFFECT_OS2 to "OS2",
            SettingsManager.BG_EFFECT_OS3 to "OS3",
        )
    }
    val bgEffectEntries = remember(bgEffectOptions) {
        bgEffectOptions.map { DropdownItem(title = it.second) }
    }
    val selectedBgEffectIndex = bgEffectOptions
        .indexOfFirst { (version, _) -> version == bgEffectVersion }
        .takeIf { it >= 0 }
        ?: 1
    val selectedPlayerLandscapeStyle = playerLandscapeStyleOptions
        .indexOfFirst { (style, _) -> style == playerLandscapeStyle }
        .takeIf { it >= 0 }
        ?: 0
    val playerLandscapeStyleEntries = remember(playerLandscapeStyleOptions) {
        playerLandscapeStyleOptions.map { (_, label) -> DropdownItem(title = label) }
    }
    val musicVideoOrientationOptions = listOf(
        SettingsManager.MUSIC_VIDEO_ORIENTATION_SYSTEM to
            stringResource(R.string.settings_music_video_orientation_system),
        SettingsManager.MUSIC_VIDEO_ORIENTATION_VIDEO to
            stringResource(R.string.settings_music_video_orientation_video),
        SettingsManager.MUSIC_VIDEO_ORIENTATION_LANDSCAPE to
            stringResource(R.string.settings_music_video_orientation_landscape),
        SettingsManager.MUSIC_VIDEO_ORIENTATION_PORTRAIT to
            stringResource(R.string.settings_music_video_orientation_portrait)
    )
    val selectedMusicVideoOrientation = musicVideoOrientationOptions
        .indexOfFirst { (orientation, _) -> orientation == musicVideoOrientation }
        .takeIf { it >= 0 }
        ?: 1
    val musicVideoOrientationEntries = remember(musicVideoOrientationOptions) {
        musicVideoOrientationOptions.map { (_, label) -> DropdownItem(title = label) }
    }
    val systemBarsModeLabels = listOf(
        stringResource(R.string.settings_system_bars_show_both),
        stringResource(R.string.settings_system_bars_hide_status),
        stringResource(R.string.settings_system_bars_hide_navigation),
        stringResource(R.string.settings_system_bars_hide_both)
    )
    val systemBarsModeComments = listOf(
        stringResource(R.string.settings_system_bars_show_both_comment),
        stringResource(R.string.settings_system_bars_hide_status_comment),
        stringResource(R.string.settings_system_bars_hide_navigation_comment),
        stringResource(R.string.settings_system_bars_hide_both_comment)
    )
    val selectedSystemBarsMode = systemBarsMode.coerceIn(systemBarsModeLabels.indices)
    val immersivePlayerSectionLabel = stringResource(R.string.settings_immersive_player_section)
    val playerSystemBarsModeLabels = listOf(
        stringResource(R.string.settings_player_immersive_disabled),
        stringResource(R.string.settings_player_immersive_sync),
        stringResource(R.string.settings_system_bars_show_both),
        stringResource(R.string.settings_system_bars_hide_status),
        stringResource(R.string.settings_system_bars_hide_navigation),
        stringResource(R.string.settings_system_bars_hide_both)
    )
    val selectedPlayerSystemBarsMode = playerSystemBarsMode.coerceIn(playerSystemBarsModeLabels.indices)
    val landscapePlayerSectionLabel = stringResource(R.string.settings_player_landscape_section)
    val landscapeHideEnableLabel = stringResource(R.string.settings_player_landscape_hide_enable)
    val landscapeHideDisableLabel = stringResource(R.string.settings_player_landscape_hide_disable)
    val immersiveModeEntries = remember(
        systemBarsModeLabels,
        systemBarsModeComments,
        selectedSystemBarsMode,
        playerSystemBarsModeLabels,
        selectedPlayerSystemBarsMode,
        hideLandscapeBars,
        immersivePlayerSectionLabel,
        landscapePlayerSectionLabel,
        landscapeHideEnableLabel,
        landscapeHideDisableLabel
    ) {
        listOf(
            DropdownEntry(
                items = systemBarsModeLabels.mapIndexed { index, label ->
                    DropdownItem(
                        text = label,
                        summary = systemBarsModeComments[index],
                        selected = selectedPlayerSystemBarsMode == SettingsManager.PLAYER_SYSTEM_BARS_SYNC &&
                            index == selectedSystemBarsMode,
                        onClick = {
                            scope.launch {
                                settingsManager.setSystemBarsMode(index)
                                settingsManager.setPlayerSystemBarsMode(
                                    SettingsManager.PLAYER_SYSTEM_BARS_SYNC
                                )
                            }
                        }
                    )
                }
            ),
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = immersivePlayerSectionLabel,
                        enabled = false
                    )
                ) + playerSystemBarsModeLabels.mapIndexed { index, label ->
                    DropdownItem(
                        text = label,
                        selected = index == selectedPlayerSystemBarsMode,
                        onClick = {
                            scope.launch { settingsManager.setPlayerSystemBarsMode(index) }
                        }
                    )
                }
            ),
            DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = landscapePlayerSectionLabel,
                        enabled = false
                    ),
                    DropdownItem(
                        text = landscapeHideDisableLabel,
                        selected = !hideLandscapeBars,
                        onClick = {
                            scope.launch { settingsManager.setPlayerLandscapeHideSystemBars(false) }
                        }
                    ),
                    DropdownItem(
                        text = landscapeHideEnableLabel,
                        selected = hideLandscapeBars,
                        onClick = {
                            scope.launch { settingsManager.setPlayerLandscapeHideSystemBars(true) }
                        }
                    )
                )
            )
        )
    }

    val themeLabels = listOf(
        stringResource(R.string.theme_follow_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark)
    )
    val selectedThemeMode = themeMode.coerceIn(themeLabels.indices)
    val themeEntries = remember(themeLabels) { themeLabels.map { DropdownItem(title = it) } }
    val topBarBlurLabels = listOf(
        stringResource(R.string.settings_top_bar_blur_off),
        stringResource(R.string.settings_top_bar_blur_gaussian),
        stringResource(R.string.settings_top_bar_blur_progressive)
    )
    val topBarBlurEntries = remember(topBarBlurLabels) { topBarBlurLabels.map { DropdownItem(title = it) } }
    val listQualityDisplayLabels = listOf(
        stringResource(R.string.settings_list_quality_display_tablet),
        stringResource(R.string.settings_list_quality_display_phone),
        stringResource(R.string.settings_list_quality_display_always)
    )
    val listQualityDisplayEntries = remember(listQualityDisplayLabels) {
        listQualityDisplayLabels.map { DropdownItem(title = it) }
    }

    val monetMode by settingsManager.monetColorMode.collectCachedAsState("monetMode", 0)
    val monetLabels = listOf(
        stringResource(R.string.settings_monet_off),
        stringResource(R.string.settings_monet_wallpaper),
        stringResource(R.string.settings_monet_cover)
    )
    val selectedMonetMode = monetMode.coerceIn(monetLabels.indices)
    val monetEntries = remember(monetLabels) { monetLabels.map { DropdownItem(title = it) } }

    val languageOptions = listOf(
        SettingsManager.APP_LANGUAGE_SYSTEM to stringResource(R.string.settings_language_system),
        SettingsManager.APP_LANGUAGE_ZH_CN to stringResource(R.string.settings_language_simplified_chinese),
        SettingsManager.APP_LANGUAGE_ZH_TW to stringResource(R.string.settings_language_traditional_chinese),
        SettingsManager.APP_LANGUAGE_EN to stringResource(R.string.settings_language_english),
        SettingsManager.APP_LANGUAGE_JA to stringResource(R.string.settings_language_japanese),
        SettingsManager.APP_LANGUAGE_KO to stringResource(R.string.settings_language_korean),
        SettingsManager.APP_LANGUAGE_DE to stringResource(R.string.settings_language_german),
        SettingsManager.APP_LANGUAGE_FR to stringResource(R.string.settings_language_french),
        SettingsManager.APP_LANGUAGE_RU to stringResource(R.string.settings_language_russian),
        SettingsManager.APP_LANGUAGE_TR to stringResource(R.string.settings_language_turkish),
        SettingsManager.APP_LANGUAGE_AR to stringResource(R.string.settings_language_arabic)
    )
    val selectedLanguageIndex = languageOptions.indexOfFirst { it.first == appLanguage }.takeIf { it >= 0 } ?: 0
    val languageEntries = remember(languageOptions) {
        languageOptions.map { (_, label) -> DropdownItem(title = label) }
    }
    val languageSummary = when (languageOptions.getOrNull(selectedLanguageIndex)?.first) {
        SettingsManager.APP_LANGUAGE_ZH_CN -> stringResource(R.string.settings_language_summary_simplified_chinese)
        SettingsManager.APP_LANGUAGE_ZH_TW -> stringResource(R.string.settings_language_summary_traditional_chinese)
        SettingsManager.APP_LANGUAGE_EN -> stringResource(R.string.settings_language_summary_english)
        SettingsManager.APP_LANGUAGE_JA -> stringResource(R.string.settings_language_summary_japanese)
        SettingsManager.APP_LANGUAGE_KO -> stringResource(R.string.settings_language_summary_korean)
        SettingsManager.APP_LANGUAGE_DE -> stringResource(R.string.settings_language_summary_german)
        SettingsManager.APP_LANGUAGE_FR -> stringResource(R.string.settings_language_summary_french)
        SettingsManager.APP_LANGUAGE_RU -> stringResource(R.string.settings_language_summary_russian)
        SettingsManager.APP_LANGUAGE_TR -> stringResource(R.string.settings_language_summary_turkish)
        SettingsManager.APP_LANGUAGE_AR -> stringResource(R.string.settings_language_summary_arabic)
        else -> stringResource(R.string.settings_language_summary_system)
    }
    // The classic note icon is the default again; the legacy "traditional" entry rendered
    // the same artwork, so it is folded into the default instead of offering a duplicate.
    val appIconOptions = listOf(
        SettingsManager.APP_ICON_STYLE_DEFAULT to stringResource(R.string.settings_app_icon_default),
        SettingsManager.APP_ICON_STYLE_ANIME to stringResource(R.string.settings_app_icon_anime),
        SettingsManager.APP_ICON_STYLE_LOLI to stringResource(R.string.settings_app_icon_loli)
    )
    val selectedAppIconIndex = appIconOptions.indexOfFirst { it.first == appIconStyle }
        .takeIf { it >= 0 }
        ?: 0
    val appIconEntries = remember(appIconOptions) {
        appIconOptions.map { (_, label) -> DropdownItem(title = label) }
    }
    val appShortcutOrder by settingsManager.appShortcutOrder.collectAsState(
        initial = SettingsManager.DEFAULT_APP_SHORTCUT_ORDER
    )

    val bottomBarStyles = remember {
        listOf(
            BottomBarStyle.Normal,
            BottomBarStyle.Floating,
            BottomBarStyle.LiquidGlass,
            BottomBarStyle.FloatingPill
        )
    }
    val bottomBarNormalLabel = stringResource(R.string.bottom_bar_style_normal)
    val bottomBarFloatingLabel = stringResource(R.string.bottom_bar_style_floating)
    val bottomBarLiquidLabel = stringResource(R.string.bottom_bar_style_liquid)
    val bottomBarFloatingPillLabel = stringResource(R.string.bottom_bar_style_floating_pill)
    val bottomBarStyleEntries = remember(
        bottomBarNormalLabel,
        bottomBarFloatingLabel,
        bottomBarLiquidLabel,
        bottomBarFloatingPillLabel
    ) {
        listOf(
            DropdownItem(title = bottomBarNormalLabel),
            DropdownItem(title = bottomBarFloatingLabel),
            DropdownItem(title = bottomBarLiquidLabel),
            DropdownItem(title = bottomBarFloatingPillLabel)
        )
    }
    val selectedBottomBarStyleIndex =
        bottomBarStyles.indexOf(bottomBarStyle).takeIf { it >= 0 } ?: 0
    val bottomBarStyleSummary = when (bottomBarStyle) {
        BottomBarStyle.Normal -> stringResource(R.string.settings_bottom_bar_style_summary_normal)
        BottomBarStyle.Floating -> stringResource(R.string.settings_bottom_bar_style_summary_floating)
        BottomBarStyle.LiquidGlass -> stringResource(R.string.settings_bottom_bar_style_summary_liquid)
        BottomBarStyle.FloatingPill -> stringResource(R.string.settings_bottom_bar_style_summary_floating_pill)
    }

    val isTabletDevice = context.resources.configuration.smallestScreenWidthDp >= 600
    val categoryGridRange = if (isTabletDevice) 5..8 else 1..4
    val categoryGridEntries = remember(context, isTabletDevice) {
        categoryGridRange.map { columns ->
            DropdownItem(
                title = context.getString(R.string.settings_category_grid_columns_option, columns),
                summary = when (columns) {
                    1 -> context.getString(R.string.settings_category_grid_columns_option_summary_single)
                    4, 8 -> context.getString(R.string.settings_category_grid_columns_option_summary_dense)
                    else -> context.getString(R.string.settings_category_grid_columns_option_summary_default)
                }
            )
        }
    }
    val phoneSongGridRange = 1..4
    val tabletSongGridRange = 3..8
    val phoneSongGridEntries = remember(context) {
        phoneSongGridRange.map { DropdownItem(title = context.getString(R.string.settings_category_grid_columns_option, it)) }
    }
    val tabletSongGridEntries = remember(context) {
        tabletSongGridRange.map { DropdownItem(title = context.getString(R.string.settings_category_grid_columns_option, it)) }
    }
    val sortMenuStyleEntries = remember(context) {
        listOf(
            DropdownItem(title = context.getString(R.string.settings_sort_menu_style_dropdown)),
            DropdownItem(title = context.getString(R.string.settings_sort_menu_style_bottom_sheet))
        )
    }

    val startupPosterPicker = rememberAppearanceImagePicker(
        currentUri = startupPosterUri,
        imageName = "startup_poster",
        cropTitle = stringResource(R.string.settings_startup_poster_image),
        enableCrop = true,
        defaultRatio = 9f / 16f,
        onImagePersisted = settingsManager::setStartupPosterUri
    )
    val appWallpaperPicker = rememberAppearanceImagePicker(
        currentUri = appWallpaperUri,
        imageName = "app_wallpaper",
        cropTitle = stringResource(R.string.settings_app_wallpaper_image),
        enableCrop = true,
        defaultRatio = null,
        onImagePersisted = settingsManager::setAppWallpaperUri
    )
    val playerBackgroundPicker = rememberAppearanceImagePicker(
        currentUri = playerBackgroundUri,
        imageName = "player_background",
        cropTitle = stringResource(R.string.settings_player_background_image),
        enableCrop = true,
        defaultRatio = null,
        onImagePersisted = settingsManager::setPlayerBackgroundUri
    )
    val hiResLogoPicker = rememberAppearanceImagePicker(
        currentUri = hiResLogoUri,
        imageName = "hi_res_logo",
        enableCrop = false,
        onImagePersisted = settingsManager::setHiResLogoUri
    )
    val dynamicCoverPermissionLauncher = rememberDynamicCoverPermissionLauncher(settingsManager)
    val musicVideoSyncPermissionLauncher = rememberMusicVideoSyncPermissionLauncher(settingsManager)
    val dynamicCoverFolderPicker = rememberDynamicCoverFolderPicker(
        currentFolders = dynamicCoverCustomFolders,
        settingsManager = settingsManager
    )
    val musicVideoFolderPicker = rememberMusicVideoFolderPicker(
        currentFolders = musicVideoCustomFolders,
        settingsManager = settingsManager
    )

    if (page == APPEARANCE_PAGE_HUB) {
        SmallTitle(text = stringResource(R.string.settings_appearance))
        SettingsCardGroup {
            Column {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_appearance_theme_page) {
                ArrowPreference(
                    title = stringResource(R.string.settings_appearance_theme_page),
                    summary = stringResource(R.string.settings_appearance_theme_page_summary),
                    onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_THEME) }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_appearance_system_bars_page) {
                ArrowPreference(
                    title = stringResource(R.string.settings_appearance_system_bars_page),
                    summary = stringResource(R.string.settings_appearance_system_bars_page_summary),
                    onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_SYSTEM_BARS) }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_appearance_wallpaper_page) {
                ArrowPreference(
                    title = stringResource(R.string.settings_appearance_wallpaper_page),
                    summary = stringResource(R.string.settings_appearance_wallpaper_page_summary),
                    onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_WALLPAPER) }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_appearance_player_page) {
                ArrowPreference(
                    title = stringResource(R.string.settings_appearance_player_page),
                    summary = stringResource(R.string.settings_appearance_player_page_summary),
                    onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_PLAYER) }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_appearance_list_page) {
                ArrowPreference(
                    title = stringResource(R.string.settings_appearance_list_page),
                    summary = stringResource(R.string.settings_appearance_list_page_summary),
                    onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_LIST) }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_bottom_dock_items) {
                ArrowPreference(
                    title = stringResource(R.string.settings_bottom_dock_items),
                    summary = stringResource(R.string.settings_bottom_dock_items_summary),
                    onClick = onNavigateToBottomNavigationSettings
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_font_settings) {
                ArrowPreference(
                    title = stringResource(R.string.settings_font_settings),
                    summary = stringResource(R.string.settings_lyric_font),
                    onClick = onNavigateToLyricFont
                )
                } // search-anchor:end

            }
        }
        SettingsHomeCustomizeSection(
            highlightKey = highlightKey,
            onOpenHomeDisplay = onNavigateToHomeDisplay
        )
        return
    }

    if (page == APPEARANCE_PAGE_THEME) SmallTitle(text = stringResource(R.string.settings_appearance_theme_page))
    if (page == APPEARANCE_PAGE_SYSTEM_BARS) SmallTitle(text = stringResource(R.string.settings_appearance_system_bars_page))
    if (page == APPEARANCE_PAGE_WALLPAPER) SmallTitle(text = stringResource(R.string.settings_appearance_wallpaper_page))
    if (page == APPEARANCE_PAGE_PLAYER) SmallTitle(text = stringResource(R.string.settings_appearance_player_page))
    if (page == APPEARANCE_PAGE_LIST) SmallTitle(text = stringResource(R.string.settings_appearance_list_page))

    if (page == APPEARANCE_PAGE_THEME) SettingsCardGroup {
        Column {
            SettingsFocusAnchor(active = highlightKey == "theme_mode") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_theme_mode) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_theme_mode),
                    summary = stringResource(R.string.settings_theme_mode_summary),
                    items = themeEntries,
                    selectedIndex = selectedThemeMode,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setThemeMode(index) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "monet_color") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_monet_color) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_monet_color),
                    summary = stringResource(R.string.settings_monet_color_summary),
                    items = monetEntries,
                    selectedIndex = selectedMonetMode,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setMonetColorMode(index) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_bg_theme") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_bg_theme) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_bg_theme),
                    summary = stringResource(R.string.settings_player_bg_theme_summary),
                    items = themeEntries,
                    selectedIndex = playerBgTheme.coerceIn(themeLabels.indices),
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setPlayerBackgroundTheme(index) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "top_bar_blur_style") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_top_bar_blur_title) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_top_bar_blur_title),
                    summary = stringResource(R.string.settings_top_bar_blur_summary),
                    items = topBarBlurEntries,
                    selectedIndex = topBarBlurStyle.coerceIn(topBarBlurLabels.indices),
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setTopBarBlurStyle(index) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_language) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_language),
                summary = languageSummary,
                items = languageEntries,
                selectedIndex = selectedLanguageIndex,
                onSelectedIndexChange = { index ->
                    languageOptions.getOrNull(index)?.first?.let { language ->
                        scope.launch {
                            settingsManager.setAppLanguage(language)
                            if (language == SettingsManager.APP_LANGUAGE_SYSTEM) {
                                context.resetPlatformApplicationLocale()
                            } else {
                                context.syncPlatformApplicationLocale(language)
                            }
                        }
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_app_font_scale) {
            SettingsIntSliderPreference(
                title = stringResource(R.string.settings_app_font_scale),
                summary = stringResource(R.string.settings_app_font_scale_summary),
                value = appFontScalePercent,
                valueRange = SettingsManager.APP_FONT_SCALE_MIN_PERCENT..
                    SettingsManager.APP_FONT_SCALE_MAX_PERCENT,
                valueText = "$appFontScalePercent%",
                steps = SettingsManager.APP_FONT_SCALE_MAX_PERCENT -
                    SettingsManager.APP_FONT_SCALE_MIN_PERCENT - 1,
                showKeyPoints = false,
                onValueChange = {
                    scope.launch { settingsManager.setAppFontScalePercent(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_app_display_scale) {
            SettingsIntSliderPreference(
                title = stringResource(R.string.settings_app_display_scale),
                summary = stringResource(R.string.settings_app_display_scale_summary),
                value = appDisplayScalePercent,
                valueRange = SettingsManager.APP_DISPLAY_SCALE_MIN_PERCENT..
                    SettingsManager.APP_DISPLAY_SCALE_MAX_PERCENT,
                valueText = "$appDisplayScalePercent%",
                steps = SettingsManager.APP_DISPLAY_SCALE_MAX_PERCENT -
                    SettingsManager.APP_DISPLAY_SCALE_MIN_PERCENT - 1,
                showKeyPoints = false,
                onValueChange = {
                    scope.launch { settingsManager.setAppDisplayScalePercent(it) }
                }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "app_icon") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_app_icon) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_app_icon),
                    summary = stringResource(
                        R.string.settings_app_icon_summary,
                        appIconOptions[selectedAppIconIndex].second
                    ),
                    items = appIconEntries,
                    selectedIndex = selectedAppIconIndex,
                    onSelectedIndexChange = { index ->
                        appIconOptions.getOrNull(index)?.first?.let { style ->
                            scope.launch { settingsManager.setAppIconStyle(style) }
                        }
                    }
                )
                } // search-anchor:end

            }
            SettingsSearchAnchor(R.string.settings_recents_icon_system_theme) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_recents_icon_system_theme) {
                SwitchPreference(
                    title = stringResource(R.string.settings_recents_icon_system_theme),
                    summary = stringResource(R.string.settings_recents_icon_system_theme_summary),
                    checked = recentsIconFollowsSystemTheme,
                    onCheckedChange = { enabled ->
                        scope.launch { settingsManager.setRecentsIconFollowsSystemTheme(enabled) }
                    }
                )
                } // search-anchor:end
            }
            SettingsFocusAnchor(active = highlightKey == "desktop_shortcuts") {
                SettingsAppShortcutsPreference(
                    shortcutIds = appShortcutOrder,
                    onShortcutIdsChange = { ids ->
                        scope.launch { settingsManager.setAppShortcutOrder(ids) }
                    }
                )
            }
            CustomLauncherIconPreference()
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_widget_safe_layout) {
            SwitchPreference(
                title = stringResource(R.string.settings_widget_safe_layout),
                summary = stringResource(R.string.settings_widget_safe_layout_summary),
                checked = widgetSafeLayout,
                onCheckedChange = { enabled ->
                    scope.launch {
                        settingsManager.setWidgetSafeLayout(enabled)
                        PlaybackWidgetUpdater.setSafeLayout(context, enabled)
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_bottom_bar_style) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_bottom_bar_style),
                summary = bottomBarStyleSummary,
                items = bottomBarStyleEntries,
                selectedIndex = selectedBottomBarStyleIndex,
                onSelectedIndexChange = { index ->
                    bottomBarStyles.getOrNull(index)?.let { style ->
                        scope.launch { settingsManager.setBottomBarStyle(style) }
                    }
                }
            )
            } // search-anchor:end

        }
    }

    if (page == APPEARANCE_PAGE_SYSTEM_BARS) SettingsCardGroup {
        Column {
            SettingsFocusAnchor(
                active = highlightKey == "system_bars" ||
                    highlightKey == "player_system_bars" ||
                    highlightKey == "player_landscape_hide_system_bars"
            ) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_system_bars_mode) {
                EllaSpinnerEntriesPreference(
                    title = stringResource(R.string.settings_system_bars_mode),
                    summary = stringResource(R.string.settings_system_bars_mode_hint),
                    entries = immersiveModeEntries,
                    collapseOnSelection = false
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "system_bars_reserve_space") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_system_bars_reserve_space) {
                SwitchPreference(
                    title = stringResource(R.string.settings_system_bars_reserve_space),
                    summary = stringResource(R.string.settings_system_bars_reserve_space_summary),
                    checked = systemBarsReserveSpace,
                    enabled = systemBarsMode != SettingsManager.SYSTEM_BARS_MODE_SHOW_BOTH,
                    onCheckedChange = {
                        scope.launch { settingsManager.setSystemBarsReserveSpace(it) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_startup_poster) {
            SwitchPreference(
                title = stringResource(R.string.settings_startup_poster),
                summary = stringResource(
                    R.string.settings_startup_poster_summary,
                    startupPosterDurationMs / 1_000f
                ),
                checked = startupPosterEnabled,
                onCheckedChange = {
                    scope.launch { settingsManager.setStartupPosterEnabled(it) }
                }
            )
            } // search-anchor:end

            var showPosterDurationDialog by remember { mutableStateOf(false) }
            val posterDurationEnabled = startupPosterEnabled && startupPosterUri.isNotBlank()
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_startup_poster_duration) {
            SettingsIntSliderPreference(
                title = stringResource(R.string.settings_startup_poster_duration),
                summary = "",
                value = startupPosterDurationMs / 10,
                valueRange = (SettingsManager.STARTUP_POSTER_DURATION_MIN_MS / 10)..
                    (SettingsManager.STARTUP_POSTER_DURATION_MAX_MS / 10),
                valueText = stringResource(
                    R.string.settings_startup_poster_duration_value,
                    startupPosterDurationMs / 1_000f
                ),
                enabled = posterDurationEnabled,
                steps = 0,
                showKeyPoints = false,
                onClick = { if (posterDurationEnabled) showPosterDurationDialog = true },
                holdDownState = showPosterDurationDialog,
                onValueChange = { scope.launch { settingsManager.setStartupPosterDurationMs(it * 10) } }
            )
            } // search-anchor:end

            SettingsSecondsInputDialog(
                show = showPosterDurationDialog,
                title = stringResource(R.string.settings_startup_poster_duration),
                summary = stringResource(
                    R.string.settings_duration_input_range,
                    SettingsManager.STARTUP_POSTER_DURATION_MIN_MS / 1_000f,
                    SettingsManager.STARTUP_POSTER_DURATION_MAX_MS / 1_000f
                ),
                valueMs = startupPosterDurationMs,
                minMs = SettingsManager.STARTUP_POSTER_DURATION_MIN_MS,
                maxMs = SettingsManager.STARTUP_POSTER_DURATION_MAX_MS,
                onDismissRequest = { showPosterDurationDialog = false },
                onSave = { durationMs ->
                    scope.launch { settingsManager.setStartupPosterDurationMs(durationMs) }
                }
            )
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_startup_poster_image) {
            ArrowPreference(
                title = stringResource(R.string.settings_startup_poster_image),
                summary = if (startupPosterUri.isBlank()) {
                    stringResource(R.string.settings_custom_image_not_selected)
                } else {
                    stringResource(R.string.settings_custom_image_selected)
                },
                onClick = { startupPosterPicker.launch(arrayOf("image/*")) }
            )
            } // search-anchor:end

            if (startupPosterUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_custom_image_remove)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_custom_image_remove) {
                ArrowPreference(
                    title = stringResource(R.string.settings_custom_image_remove),
                    summary = stringResource(R.string.settings_custom_image_remove_summary),
                    onClick = {
                        scope.launch {
                            context.deletePersistedCustomImage(startupPosterUri)
                            settingsManager.setStartupPosterUri("")
                        }
                    }
                )
                } // search-anchor:end

            }
        }
    }

    if (page == APPEARANCE_PAGE_WALLPAPER) SettingsCardGroup {
        Column {
            SettingsFocusAnchor(active = highlightKey == "wallpaper") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_app_wallpaper) {
                SwitchPreference(
                    title = stringResource(R.string.settings_app_wallpaper),
                    summary = stringResource(R.string.settings_app_wallpaper_summary),
                    checked = appWallpaperEnabled,
                    onCheckedChange = {
                        scope.launch { settingsManager.setAppWallpaperEnabled(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "app_now_playing_flow_background") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_app_now_playing_flow_background) {
                SwitchPreference(
                    title = stringResource(R.string.settings_app_now_playing_flow_background),
                    summary = stringResource(R.string.settings_app_now_playing_flow_background_summary),
                    checked = appNowPlayingFlowBackground,
                    onCheckedChange = {
                        scope.launch { settingsManager.setAppNowPlayingFlowBackground(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "bg_effect_version") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_bg_effect_version) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_bg_effect_version),
                    summary = stringResource(R.string.settings_bg_effect_version_summary),
                    items = bgEffectEntries,
                    selectedIndex = selectedBgEffectIndex,
                    onSelectedIndexChange = { index ->
                        val version = bgEffectOptions.getOrNull(index)?.first ?: SettingsManager.BG_EFFECT_OS3
                        scope.launch { settingsManager.setBgEffectVersion(version) }
                    }
                )
                } // search-anchor:end

            }
            if (appWallpaperEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_app_wallpaper_image, R.string.settings_custom_image_remove, R.string.settings_wallpaper_opacity, R.string.settings_wallpaper_dim, R.string.settings_wallpaper_content_overlay)) {
                Column {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_app_wallpaper_image) {
                    ArrowPreference(
                        title = stringResource(R.string.settings_app_wallpaper_image),
                        summary = if (appWallpaperUri.isBlank()) {
                            stringResource(R.string.settings_custom_image_not_selected)
                        } else {
                            stringResource(R.string.settings_custom_image_selected)
                        },
                        onClick = { appWallpaperPicker.launch(arrayOf("image/*")) }
                    )
                    } // search-anchor:end

                    if (appWallpaperUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_custom_image_remove)) {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_custom_image_remove) {
                        ArrowPreference(
                            title = stringResource(R.string.settings_custom_image_remove),
                            summary = stringResource(R.string.settings_custom_image_remove_summary),
                            onClick = {
                                scope.launch {
                                    context.deletePersistedCustomImage(appWallpaperUri)
                                    settingsManager.setAppWallpaperUri("")
                                }
                            }
                        )
                        } // search-anchor:end

                    }
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_wallpaper_opacity) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_wallpaper_opacity),
                        summary = stringResource(R.string.settings_wallpaper_opacity_summary),
                        value = appWallpaperOpacity,
                        valueRange = 20..100,
                        valueText = "$appWallpaperOpacity%",
                        onValueChange = { scope.launch { settingsManager.setAppWallpaperOpacity(it) } }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_wallpaper_dim) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_wallpaper_dim),
                        summary = stringResource(R.string.settings_wallpaper_dim_summary),
                        value = appWallpaperDim,
                        valueRange = 0..80,
                        valueText = "$appWallpaperDim%",
                        onValueChange = { scope.launch { settingsManager.setAppWallpaperDim(it) } }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_wallpaper_content_overlay) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_wallpaper_content_overlay),
                        summary = stringResource(R.string.settings_wallpaper_content_overlay_summary),
                        value = appWallpaperContentOverlay,
                        valueRange = 0..80,
                        valueText = "$appWallpaperContentOverlay%",
                        onValueChange = { scope.launch { settingsManager.setAppWallpaperContentOverlay(it) } }
                    )
                    } // search-anchor:end

                }
            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_background) {
            SwitchPreference(
                title = stringResource(R.string.settings_player_background),
                summary = stringResource(R.string.settings_player_background_summary),
                checked = playerBackgroundEnabled,
                onCheckedChange = {
                    scope.launch { settingsManager.setPlayerBackgroundEnabled(it) }
                }
            )
            } // search-anchor:end

            if (playerBackgroundEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_player_background_image, R.string.settings_custom_image_remove, R.string.settings_player_background_opacity, R.string.settings_player_background_dim)) {
                Column {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_player_background_image) {
                    ArrowPreference(
                        title = stringResource(R.string.settings_player_background_image),
                        summary = if (playerBackgroundUri.isBlank()) {
                            stringResource(R.string.settings_custom_image_not_selected)
                        } else {
                            stringResource(R.string.settings_custom_image_selected)
                        },
                        onClick = { playerBackgroundPicker.launch(arrayOf("image/*")) }
                    )
                    } // search-anchor:end

                    if (playerBackgroundUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_custom_image_remove)) {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_custom_image_remove) {
                        ArrowPreference(
                            title = stringResource(R.string.settings_custom_image_remove),
                            summary = stringResource(R.string.settings_custom_image_remove_summary),
                            onClick = {
                                scope.launch {
                                    context.deletePersistedCustomImage(playerBackgroundUri)
                                    settingsManager.setPlayerBackgroundUri("")
                                }
                            }
                        )
                        } // search-anchor:end

                    }
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_player_background_opacity) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_player_background_opacity),
                        summary = stringResource(R.string.settings_player_background_opacity_summary),
                        value = playerBackgroundOpacity,
                        valueRange = 20..100,
                        valueText = "$playerBackgroundOpacity%",
                        onValueChange = { scope.launch { settingsManager.setPlayerBackgroundOpacity(it) } }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_player_background_dim) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_player_background_dim),
                        summary = stringResource(R.string.settings_player_background_dim_summary),
                        value = playerBackgroundDim,
                        valueRange = 0..80,
                        valueText = "$playerBackgroundDim%",
                        onValueChange = { scope.launch { settingsManager.setPlayerBackgroundDim(it) } }
                    )
                    } // search-anchor:end

                }
            }
            SettingsFocusAnchor(active = highlightKey == "beautiful_lyrics") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_beautiful_lyrics_background) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_beautiful_lyrics_background),
                    summary = stringResource(R.string.settings_beautiful_lyrics_background_summary),
                    items = beautifulLyricsBackgroundEntries,
                    selectedIndex = selectedBeautifulLyricsBackground,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setPlayerBeautifulLyricsBackground(index == 1) }
                    }
                )
                } // search-anchor:end

            }
            if (selectedBeautifulLyricsBackground == 0) {
                SettingsFocusAnchor(active = highlightKey == "player_dynamic_flow") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_player_dynamic_flow) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_player_dynamic_flow),
                        summary = stringResource(R.string.settings_player_dynamic_flow_summary),
                        checked = playerDynamicFlowEnabled,
                        onCheckedChange = {
                            scope.launch { settingsManager.setPlayerDynamicFlowEnabled(it) }
                        }
                    )
                    } // search-anchor:end

                }
                SettingsFocusAnchor(active = highlightKey == "apple_flow_speed") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_apple_flow_speed) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_apple_flow_speed),
                        summary = stringResource(R.string.settings_apple_flow_speed_summary),
                        value = playerAppleFlowSpeed,
                        valueRange = 5..60,
                        valueText = playerAppleFlowSpeed.formatBeautifulLyricsSpeed(),
                        enabled = playerDynamicFlowEnabled,
                        onValueChange = { scope.launch { settingsManager.setPlayerAppleFlowSpeed(it) } }
                    )
                    } // search-anchor:end

                }
            } else {
                SettingsFocusAnchor(active = highlightKey == "beautiful_lyrics_speed") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_beautiful_lyrics_speed) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_beautiful_lyrics_speed),
                        summary = stringResource(R.string.settings_beautiful_lyrics_speed_summary),
                        value = beautifulLyricsSpeed,
                        valueRange = 5..60,
                        valueText = beautifulLyricsSpeed.formatBeautifulLyricsSpeed(),
                        onValueChange = { scope.launch { settingsManager.setPlayerBeautifulLyricsSpeed(it) } }
                    )
                    } // search-anchor:end

                }
                SettingsFocusAnchor(active = highlightKey == "beautiful_lyrics_blur") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_beautiful_lyrics_blur) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_beautiful_lyrics_blur),
                        summary = stringResource(R.string.settings_beautiful_lyrics_blur_summary),
                        value = beautifulLyricsBlur,
                        valueRange = 0..80,
                        valueText = "${beautifulLyricsBlur}px",
                        onValueChange = { scope.launch { settingsManager.setPlayerBeautifulLyricsBlur(it) } }
                    )
                    } // search-anchor:end

                }
                SettingsFocusAnchor(active = highlightKey == "beautiful_lyrics_brightness") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_beautiful_lyrics_brightness) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_beautiful_lyrics_brightness),
                        summary = stringResource(R.string.settings_beautiful_lyrics_brightness_summary),
                        value = beautifulLyricsBrightness,
                        valueRange = 30..120,
                        valueText = "$beautifulLyricsBrightness%",
                        onValueChange = { scope.launch { settingsManager.setPlayerBeautifulLyricsBrightness(it) } }
                    )
                    } // search-anchor:end

                }
            }
        }
    }

    if (page == APPEARANCE_PAGE_LIST) SettingsCardGroup {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_sort_menu_style) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_sort_menu_style),
                summary = if (sortMenuStyle == SettingsManager.SORT_MENU_STYLE_BOTTOM_SHEET) stringResource(R.string.settings_sort_menu_style_bottom_sheet) else stringResource(R.string.settings_sort_menu_style_dropdown),
                items = sortMenuStyleEntries,
                selectedIndex = sortMenuStyle.coerceIn(sortMenuStyleEntries.indices),
                onSelectedIndexChange = { index ->
                    scope.launch { settingsManager.setSortMenuStyle(index) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_category_grid_columns) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_category_grid_columns),
                summary = stringResource(
                    R.string.settings_category_grid_columns_summary,
                    categoryGridColumns.coerceIn(categoryGridRange.first, categoryGridRange.last)
                ),
                items = categoryGridEntries,
                selectedIndex = (categoryGridColumns - categoryGridRange.first).coerceIn(categoryGridEntries.indices),
                onSelectedIndexChange = { index ->
                    scope.launch { settingsManager.setCategoryGridColumns(categoryGridRange.first + index) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_library_song_grid_columns_phone) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_library_song_grid_columns_phone),
                summary = stringResource(
                    R.string.settings_library_song_grid_columns_summary,
                    librarySongGridColumnsPhone
                ),
                items = phoneSongGridEntries,
                selectedIndex = (librarySongGridColumnsPhone - phoneSongGridRange.first)
                    .coerceIn(phoneSongGridEntries.indices),
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setLibrarySongGridColumnsPhone(phoneSongGridRange.first + index)
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_library_song_grid_columns_tablet) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_library_song_grid_columns_tablet),
                summary = stringResource(
                    R.string.settings_library_song_grid_columns_summary,
                    librarySongGridColumnsTablet
                ),
                items = tabletSongGridEntries,
                selectedIndex = (librarySongGridColumnsTablet - tabletSongGridRange.first)
                    .coerceIn(tabletSongGridEntries.indices),
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setLibrarySongGridColumnsTablet(tabletSongGridRange.first + index)
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_library_song_title_marquee) {
            SwitchPreference(
                title = stringResource(R.string.settings_library_song_title_marquee),
                summary = stringResource(R.string.settings_library_song_title_marquee_summary),
                checked = librarySongTitleMarquee,
                onCheckedChange = {
                    scope.launch { settingsManager.setLibrarySongTitleMarquee(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_open_player_on_play) {
            SwitchPreference(
                title = stringResource(R.string.settings_open_player_on_play),
                summary = stringResource(R.string.settings_open_player_on_play_summary),
                checked = openPlayerOnPlay,
                onCheckedChange = {
                    scope.launch { settingsManager.setOpenPlayerOnPlay(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_list_quality_display) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_list_quality_display),
                summary = listQualityDisplayLabels[
                    listQualityDisplayMode.coerceIn(listQualityDisplayLabels.indices)
                ],
                items = listQualityDisplayEntries,
                selectedIndex = listQualityDisplayMode.coerceIn(listQualityDisplayLabels.indices),
                onSelectedIndexChange = { index ->
                    scope.launch { settingsManager.setListQualityDisplayMode(index) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_show_play_next_in_lists) {
            SwitchPreference(
                title = stringResource(R.string.settings_show_play_next_in_lists),
                summary = stringResource(R.string.settings_show_play_next_in_lists_summary),
                checked = showPlayNextInLists,
                onCheckedChange = {
                    scope.launch { settingsManager.setShowPlayNextInLists(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_show_remove_from_playlist_button) {
            SwitchPreference(
                title = stringResource(R.string.settings_show_remove_from_playlist_button),
                summary = stringResource(R.string.settings_show_remove_from_playlist_button_summary),
                checked = showRemoveFromPlaylistButton,
                onCheckedChange = {
                    scope.launch { settingsManager.setShowRemoveFromPlaylistButton(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_list_action_menu) {
            ArrowPreference(
                title = stringResource(R.string.settings_list_action_menu),
                summary = stringResource(R.string.settings_action_menu_summary),
                onClick = { showListActionMenuSheet = true }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_song_info_layout) {
            ArrowPreference(
                title = stringResource(R.string.settings_song_info_layout),
                summary = stringResource(R.string.settings_action_menu_summary),
                onClick = { showSongInfoLayoutSheet = true }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_queue_toolbar_layout) {
            ArrowPreference(
                title = stringResource(R.string.settings_queue_toolbar_layout),
                summary = stringResource(R.string.settings_action_menu_summary),
                onClick = { showQueueToolbarSheet = true }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_exclude_search_results_from_playlist) {
            SwitchPreference(
                title = stringResource(R.string.settings_exclude_search_results_from_playlist),
                summary = stringResource(R.string.settings_exclude_search_results_from_playlist_summary),
                checked = excludeSearchResultsFromPlaylist,
                onCheckedChange = {
                    scope.launch { settingsManager.setExcludeSearchResultsFromPlaylist(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_queue_remember_scroll) {
            SwitchPreference(
                title = stringResource(R.string.settings_queue_remember_scroll),
                summary = stringResource(R.string.settings_queue_remember_scroll_summary),
                checked = queueRememberScrollPosition,
                onCheckedChange = {
                    scope.launch { settingsManager.setQueueRememberScrollPosition(it) }
                }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "search_click_playback_mode") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_search_click_playback_mode) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_search_click_playback_mode),
                    summary = stringResource(R.string.settings_search_click_playback_mode_summary),
                    items = searchClickPlaybackEntries,
                    selectedIndex = selectedSearchClickPlaybackMode,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setSearchClickPlaybackMode(index) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "auto_show_search_keyboard") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_auto_show_search_keyboard) {
                SwitchPreference(
                    title = stringResource(R.string.settings_auto_show_search_keyboard),
                    summary = stringResource(R.string.settings_auto_show_search_keyboard_summary),
                    checked = autoShowSearchKeyboard,
                    onCheckedChange = {
                        scope.launch { settingsManager.setAutoShowSearchKeyboard(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "search_reopen_behavior") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_search_reopen_behavior) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_search_reopen_behavior),
                    summary = stringResource(R.string.settings_search_reopen_behavior_summary),
                    items = searchReopenBehaviorEntries,
                    selectedIndex = selectedSearchReopenBehavior,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setSearchReopenBehavior(index) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_playlist_special_entries) {
            SwitchPreference(
                title = stringResource(R.string.settings_playlist_special_entries),
                summary = stringResource(R.string.settings_playlist_special_entries_summary),
                checked = playlistSpecialEntriesVisible,
                onCheckedChange = {
                    scope.launch { settingsManager.setPlaylistSpecialEntriesVisible(it) }
                }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "playlist_show_rating_filter") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_playlist_show_rating_filter) {
                SwitchPreference(
                    title = stringResource(R.string.settings_playlist_show_rating_filter),
                    checked = playlistShowRatingFilter || playlistShowFavoriteFilter,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setPlaylistShowRatingFilter(enabled)
                            settingsManager.setPlaylistShowFavoriteFilter(enabled)
                        }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "library_show_rating_filter") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_library_show_rating_filter) {
                SwitchPreference(
                    title = stringResource(R.string.settings_library_show_rating_filter),
                    checked = libraryShowRatingFilter,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setLibraryShowRatingFilter(enabled)
                        }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "song_rating_display_stars") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_song_rating_display_stars) {
                SwitchPreference(
                    title = stringResource(R.string.settings_song_rating_display_stars),
                    summary = if (songRatingDisplayMode == SettingsManager.SONG_RATING_DISPLAY_STARS) {
                        stringResource(R.string.settings_song_rating_display_stars_summary)
                    } else {
                        stringResource(R.string.settings_song_rating_display_number_summary)
                    },
                    checked = songRatingDisplayMode == SettingsManager.SONG_RATING_DISPLAY_STARS,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setSongRatingDisplayMode(
                                if (enabled) SettingsManager.SONG_RATING_DISPLAY_STARS
                                else SettingsManager.SONG_RATING_DISPLAY_STAR_NUMBER
                            )
                        }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_mini_player_long_press_source) {
            SwitchPreference(
                title = stringResource(R.string.settings_mini_player_long_press_source),
                summary = stringResource(R.string.settings_mini_player_long_press_source_summary),
                checked = miniPlayerLongPressSource,
                onCheckedChange = { scope.launch { settingsManager.setMiniPlayerLongPressSource(it) } }
            )
            } // search-anchor:end

        }
    }

    if (page == APPEARANCE_PAGE_PLAYER) SettingsCardGroup {
        Column {
            SettingsFocusAnchor(active = highlightKey == "hi_res_logo") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_hi_res_logo) {
                SwitchPreference(
                    title = stringResource(R.string.settings_hi_res_logo),
                    summary = stringResource(R.string.settings_hi_res_logo_summary),
                    checked = hiResLogoEnabled,
                    onCheckedChange = {
                        scope.launch { settingsManager.setHiResLogoEnabled(it) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_hi_res_logo_image) {
            ArrowPreference(
                title = stringResource(R.string.settings_hi_res_logo_image),
                summary = if (hiResLogoUri.isBlank()) {
                    stringResource(R.string.settings_hi_res_logo_default)
                } else {
                    stringResource(R.string.settings_custom_image_selected)
                },
                onClick = { hiResLogoPicker.launch(arrayOf("image/*")) }
            )
            } // search-anchor:end

            if (hiResLogoUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_custom_image_remove)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_custom_image_remove) {
                ArrowPreference(
                    title = stringResource(R.string.settings_custom_image_remove),
                    summary = stringResource(R.string.settings_custom_image_remove_summary),
                    onClick = {
                        scope.launch {
                            context.deletePersistedCustomImage(hiResLogoUri)
                            settingsManager.setHiResLogoUri("")
                        }
                    }
                )
                } // search-anchor:end

            }
        }
    }

    if (page == APPEARANCE_PAGE_PLAYER) SettingsCardGroup {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_open_player_from_notification) {
            SwitchPreference(
                title = stringResource(R.string.settings_open_player_from_notification),
                summary = stringResource(R.string.settings_open_player_from_notification_summary),
                checked = openPlayerFromNotification,
                onCheckedChange = {
                    scope.launch { settingsManager.setOpenPlayerFromNotification(it) }
                }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "player_immersive") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_immersive_cover) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_immersive_cover),
                    summary = stringResource(R.string.settings_player_immersive_cover_summary),
                    checked = playerImmersiveCover,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerImmersiveCover(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_cover_content_color") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_cover_content_color) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_cover_content_color),
                    summary = stringResource(R.string.settings_player_cover_content_color_summary),
                    checked = playerCoverContentColor,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerCoverContentColor(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_favorite_heart_pink") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_favorite_heart_color) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_favorite_heart_color),
                    summary = if (playerFavoriteHeartPink) {
                        stringResource(R.string.settings_player_favorite_heart_color_pink)
                    } else {
                        stringResource(R.string.settings_player_favorite_heart_color_monochrome)
                    },
                    items = favoriteHeartColorEntries,
                    selectedIndex = if (playerFavoriteHeartPink) 1 else 0,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setPlayerFavoriteHeartPink(index == 1) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_title_position") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_title_position) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_title_position),
                    summary = stringResource(R.string.settings_player_title_position_summary),
                    items = playerTitlePositionEntries,
                    selectedIndex = selectedPlayerTitlePosition,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setPlayerTitlePosition(index) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_page") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_page_style) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_page_style),
                    summary = stringResource(R.string.settings_player_page_style_summary),
                    items = playerPageStyleEntries,
                    selectedIndex = selectedPlayerPageStyle,
                    onSelectedIndexChange = { index ->
                        playerPageStyleOptions.getOrNull(index)?.first?.let { style ->
                            scope.launch { settingsManager.setPlayerPageStyle(style) }
                        }
                    }
                )
                } // search-anchor:end

            }
            if (playerPageStyle == SettingsManager.PLAYER_PAGE_STYLE_APPLE_MUSIC /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_apple_music_player_immersive_cover, R.string.settings_apple_music_use_apple_favorite)) {
                SettingsFocusAnchor(active = highlightKey == "player_apple_music_immersive_cover") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_apple_music_player_immersive_cover) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_apple_music_player_immersive_cover),
                        summary = stringResource(R.string.settings_apple_music_player_immersive_cover_summary),
                        checked = appleMusicPlayerImmersiveCover,
                        onCheckedChange = {
                            scope.launch { settingsManager.setAppleMusicPlayerImmersiveCover(it) }
                        }
                    )
                    } // search-anchor:end

                }
                SettingsFocusAnchor(active = highlightKey == "apple_music_use_apple_favorite") {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_apple_music_use_apple_favorite) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_apple_music_use_apple_favorite),
                        summary = stringResource(R.string.settings_apple_music_use_apple_favorite_summary),
                        checked = appleMusicUseAppleFavorite,
                        onCheckedChange = {
                            scope.launch { settingsManager.setAppleMusicUseAppleFavorite(it) }
                        }
                    )
                    } // search-anchor:end

                }
            }
            SettingsSearchAnchor(R.string.settings_player_center_title) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_center_title) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_center_title),
                    summary = stringResource(R.string.settings_player_center_title_summary),
                    checked = playerCenterTitle,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerCenterTitle(it) } }
                )
                } // search-anchor:end
            }
            val playerShowFavoriteButton by settingsManager.playerShowFavoriteButton.collectAsStateSeeded(initial = true)
            val playerTitleMarquee by settingsManager.playerTitleMarquee.collectAsStateSeeded(initial = true)
            val playerSubtitleMarquee by settingsManager.playerSubtitleMarquee.collectAsStateSeeded(initial = true)
            val playerTitleOpensAlbum by settingsManager.playerTitleOpensAlbum.collectAsStateSeeded(initial = false)
            SettingsSearchAnchor(R.string.settings_player_show_favorite_button) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_show_favorite_button) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_show_favorite_button),
                    summary = stringResource(R.string.settings_player_show_favorite_button_summary),
                    checked = playerShowFavoriteButton,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerShowFavoriteButton(it) } }
                )
                } // search-anchor:end
            }
            SettingsSearchAnchor(R.string.settings_player_title_marquee) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_title_marquee) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_title_marquee),
                    summary = stringResource(R.string.settings_player_title_marquee_summary),
                    checked = playerTitleMarquee,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerTitleMarquee(it) } }
                )
                } // search-anchor:end
            }
            SettingsSearchAnchor(R.string.settings_player_subtitle_marquee) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_subtitle_marquee) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_subtitle_marquee),
                    summary = stringResource(R.string.settings_player_subtitle_marquee_summary),
                    checked = playerSubtitleMarquee,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerSubtitleMarquee(it) } }
                )
                } // search-anchor:end
            }
            SettingsSearchAnchor(R.string.settings_player_title_opens_album) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_title_opens_album) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_title_opens_album),
                    summary = stringResource(R.string.settings_player_title_opens_album_summary),
                    checked = playerTitleOpensAlbum,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerTitleOpensAlbum(it) } }
                )
                } // search-anchor:end
            }
            SettingsFocusAnchor(active = highlightKey == "player_landscape") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_landscape_style) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_landscape_style),
                    summary = stringResource(
                        R.string.settings_player_landscape_style_summary,
                        playerLandscapeStyleOptions[selectedPlayerLandscapeStyle].second
                    ),
                    items = playerLandscapeStyleEntries,
                    selectedIndex = selectedPlayerLandscapeStyle,
                    onSelectedIndexChange = { index ->
                        playerLandscapeStyleOptions.getOrNull(index)?.first?.let { style ->
                            scope.launch { settingsManager.setPlayerLandscapeStyle(style) }
                        }
                    }
                )
                } // search-anchor:end

            }
            SettingsSearchAnchor(R.string.settings_player_clock_color) {
                val clockColorEntries = listOf(
                    DropdownItem(title = stringResource(R.string.settings_player_clock_color_cover)),
                    DropdownItem(title = stringResource(R.string.settings_player_clock_color_white)),
                    DropdownItem(title = stringResource(R.string.settings_player_clock_color_light_gray))
                )
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_clock_color) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_player_clock_color),
                    summary = clockColorEntries[playerClockColor].text,
                    items = clockColorEntries,
                    selectedIndex = playerClockColor,
                    onSelectedIndexChange = { color -> scope.launch { settingsManager.setPlayerClockColor(color) } }
                )
                } // search-anchor:end
            }
            SettingsFocusAnchor(active = highlightKey == "transport_button_outlines") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_transport_button_outlines) {
                SwitchPreference(
                    title = stringResource(R.string.settings_transport_button_outlines),
                    summary = stringResource(R.string.settings_transport_button_outlines_summary),
                    checked = transportButtonOutlines,
                    onCheckedChange = {
                        scope.launch { settingsManager.setTransportButtonOutlines(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_quality_chip_outline") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_quality_chip_outline) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_quality_chip_outline),
                    summary = stringResource(R.string.settings_player_quality_chip_outline_summary),
                    checked = playerQualityChipOutline,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerQualityChipOutline(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_tap_seek") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_tap_seek) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_tap_seek),
                    summary = stringResource(R.string.settings_player_tap_seek_summary),
                    checked = playerTapSeekEnabled,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerTapSeekEnabled(it) }
                    }
                )
                } // search-anchor:end

            }
            LyricSourcePriorityBlock(
                title = stringResource(R.string.settings_player_progress_info_items),
                subtitle = stringResource(R.string.settings_player_progress_info_items_summary),
                defaultOrder = SettingsManager.DEFAULT_PLAYER_PROGRESS_INFO_PRIORITY,
                items = listOf(
                    LyricSourcePreferenceItem(
                        id = SettingsManager.PLAYER_PROGRESS_INFO_QUALITY,
                        title = stringResource(R.string.settings_player_progress_show_quality),
                        summary = ""
                    ),
                    LyricSourcePreferenceItem(
                        id = SettingsManager.PLAYER_PROGRESS_INFO_AUDIO,
                        title = stringResource(R.string.settings_player_progress_show_audio_info),
                        summary = ""
                    ),
                    LyricSourcePreferenceItem(
                        id = SettingsManager.PLAYER_PROGRESS_INFO_OUTPUT,
                        title = stringResource(R.string.settings_player_progress_show_output_device),
                        summary = ""
                    )
                ).orderedByEnabledIds(
                    SettingsManager.normalizePlayerProgressInfoPriority(playerProgressInfoPriority)
                ),
                onOrderChange = { priority ->
                    scope.launch { settingsManager.setPlayerProgressInfoPriority(priority) }
                }
            )
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_progress_long_press_cycle) {
            SwitchPreference(
                title = stringResource(R.string.settings_player_progress_long_press_cycle),
                summary = stringResource(R.string.settings_player_progress_long_press_cycle_summary),
                checked = playerProgressLongPressCycle,
                onCheckedChange = { scope.launch { settingsManager.setPlayerProgressLongPressCycle(it) } }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_progress_info_separated) {
            SwitchPreference(
                title = stringResource(R.string.settings_player_progress_info_separated),
                summary = stringResource(R.string.settings_player_progress_info_separated_summary),
                checked = playerProgressInfoSeparated,
                onCheckedChange = { scope.launch { settingsManager.setPlayerProgressInfoSeparated(it) } }
            )
            } // search-anchor:end

            // Issue #674: only the waveform-type progress styles have bars to tune.
            if (playerProgressStyle != SettingsManager.PLAYER_PROGRESS_STYLE_GLOW /* search-reveal */ || SettingsSearchFocus.reveals(R.string.player_waveform_scale_animation, R.string.player_waveform_density, R.string.player_waveform_peak_height)) {
                val waveformDensityRange =
                    SettingsManager.MIN_PLAYER_WAVEFORM_DENSITY..SettingsManager.MAX_PLAYER_WAVEFORM_DENSITY
                val waveformPeakHeightRange =
                    SettingsManager.MIN_PLAYER_WAVEFORM_PEAK_HEIGHT..SettingsManager.MAX_PLAYER_WAVEFORM_PEAK_HEIGHT
                // search-anchor:start
                SettingsSearchAnchor(R.string.player_waveform_scale_animation) {
                SwitchPreference(
                    title = stringResource(R.string.player_waveform_scale_animation),
                    summary = stringResource(R.string.player_waveform_scale_animation_summary),
                    checked = playerWaveformScaleAnimation,
                    onCheckedChange = { scope.launch { settingsManager.setPlayerWaveformScaleAnimation(it) } }
                )
                } // search-anchor:end
                // search-anchor:start
                SettingsSearchAnchor(R.string.player_waveform_density) {
                SettingsIntSliderPreference(
                    title = stringResource(R.string.player_waveform_density),
                    summary = stringResource(R.string.player_waveform_density_summary),
                    valueText = "${playerWaveformDensity.coerceIn(waveformDensityRange)}%",
                    value = playerWaveformDensity.coerceIn(waveformDensityRange),
                    valueRange = waveformDensityRange,
                    steps = WaveformProgressTuning.sliderSteps(
                        waveformDensityRange,
                        WaveformProgressTuning.DENSITY_SLIDER_STEP
                    ),
                    onValueChange = {
                        val next = WaveformProgressTuning.snapToStep(it, WaveformProgressTuning.DENSITY_SLIDER_STEP)
                        scope.launch { settingsManager.setPlayerWaveformDensity(next.coerceIn(waveformDensityRange)) }
                    }
                )
                } // search-anchor:end
                // search-anchor:start
                SettingsSearchAnchor(R.string.player_waveform_peak_height) {
                SettingsIntSliderPreference(
                    title = stringResource(R.string.player_waveform_peak_height),
                    summary = stringResource(R.string.player_waveform_peak_height_summary),
                    valueText = "${playerWaveformPeakHeight.coerceIn(waveformPeakHeightRange)}%",
                    value = playerWaveformPeakHeight.coerceIn(waveformPeakHeightRange),
                    valueRange = waveformPeakHeightRange,
                    steps = WaveformProgressTuning.sliderSteps(
                        waveformPeakHeightRange,
                        WaveformProgressTuning.PEAK_HEIGHT_SLIDER_STEP
                    ),
                    onValueChange = {
                        val next = WaveformProgressTuning.snapToStep(it, WaveformProgressTuning.PEAK_HEIGHT_SLIDER_STEP)
                        scope.launch { settingsManager.setPlayerWaveformPeakHeight(next.coerceIn(waveformPeakHeightRange)) }
                    }
                )
                } // search-anchor:end
            }

            val audioVisualizerHeightRange =
                SettingsManager.MIN_AUDIO_VISUALIZER_HEIGHT..SettingsManager.MAX_AUDIO_VISUALIZER_HEIGHT
            // search-anchor:start
            SettingsSearchAnchor(R.string.player_visualizer_height) {
            SettingsIntSliderPreference(
                title = stringResource(R.string.player_visualizer_height),
                summary = stringResource(R.string.player_visualizer_height_summary),
                valueText = "${audioVisualizerHeight.coerceIn(audioVisualizerHeightRange)}%",
                value = audioVisualizerHeight.coerceIn(audioVisualizerHeightRange),
                valueRange = audioVisualizerHeightRange,
                steps = com.ella.music.ui.player.AUDIO_VISUALIZER_HEIGHT_SLIDER_STEPS,
                onValueChange = {
                    val next = com.ella.music.ui.player.snapAudioVisualizerHeight(it)
                    scope.launch { settingsManager.setAudioVisualizerHeight(next) }
                }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "player_cover_swipe") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_cover_swipe) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_cover_swipe),
                    summary = stringResource(R.string.settings_player_cover_swipe_summary),
                    checked = playerCoverSwipeEnabled,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerCoverSwipeEnabled(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_show_total_duration") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_show_total_duration) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_show_total_duration),
                    summary = stringResource(R.string.settings_player_show_total_duration_summary),
                    checked = playerShowTotalDuration,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerShowTotalDuration(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "sleep_timer_queue") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_sleep_timer_show_queue) {
                SwitchPreference(
                    title = stringResource(R.string.settings_sleep_timer_show_queue),
                    summary = stringResource(R.string.settings_sleep_timer_show_queue_summary),
                    checked = sleepTimerShowQueue,
                    onCheckedChange = {
                        scope.launch { settingsManager.setSleepTimerShowQueue(it) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "player_show_song_annotation") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_player_show_song_annotation) {
                SwitchPreference(
                    title = stringResource(R.string.settings_player_show_song_annotation),
                    summary = stringResource(R.string.settings_player_show_song_annotation_summary),
                    checked = playerShowSongAnnotation,
                    onCheckedChange = {
                        scope.launch { settingsManager.setPlayerShowSongAnnotation(it) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_cover_long_press_preview) {
            SwitchPreference(
                title = stringResource(R.string.settings_player_cover_long_press_preview),
                summary = stringResource(R.string.settings_player_cover_long_press_preview_summary),
                checked = playerCoverLongPressPreviewEnabled,
                onCheckedChange = {
                    scope.launch { settingsManager.setPlayerCoverLongPressPreviewEnabled(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_action_menu) {
            ArrowPreference(
                title = stringResource(R.string.settings_player_action_menu),
                summary = stringResource(R.string.settings_player_shortcut_items_summary),
                onClick = { onNavigateToAppearancePage(APPEARANCE_PAGE_PLAYER_ACTION_MENU) }
            )
            } // search-anchor:end

        }
    }

    ActionMenuReorderableSheet(
        show = showListActionMenuSheet,
        title = stringResource(R.string.settings_list_action_menu),
        subtitle = stringResource(R.string.settings_action_menu_summary),
        savedLayout = listActionMenuLayout,
        defaultOrder = ActionMenuIds.listDefaults,
        onDismissRequest = { showListActionMenuSheet = false },
        onSave = { value ->
            scope.launch { settingsManager.setListActionMenuLayout(value) }
        }
    )
    ActionMenuReorderableSheet(
        show = showSongInfoLayoutSheet,
        title = stringResource(R.string.settings_song_info_layout),
        subtitle = stringResource(R.string.settings_action_menu_summary),
        savedLayout = songInfoLayout,
        defaultOrder = ActionMenuIds.songInfoDefaults,
        onDismissRequest = { showSongInfoLayoutSheet = false },
        onSave = { value ->
            scope.launch { settingsManager.setSongInfoLayout(value) }
        }
    )
    ActionMenuReorderableSheet(
        show = showQueueToolbarSheet,
        title = stringResource(R.string.settings_queue_toolbar_layout),
        subtitle = stringResource(R.string.settings_action_menu_summary),
        savedLayout = queueToolbarLayout,
        defaultOrder = ActionMenuIds.queueToolbarDefaults,
        onDismissRequest = { showQueueToolbarSheet = false },
        onSave = { value ->
            scope.launch { settingsManager.setQueueToolbarLayout(value) }
        }
    )
}

private fun Int.formatBeautifulLyricsSpeed(): String {
    val whole = this / 10
    val decimal = this % 10
    return if (decimal == 0) "${whole}x" else "$whole.${decimal}x"
}
