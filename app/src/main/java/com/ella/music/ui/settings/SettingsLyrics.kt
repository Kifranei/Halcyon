package com.ella.music.ui.settings

import com.ella.music.ui.components.EllaIcons
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.EllaMiuixSheetColumn
import top.yukonga.miuix.kmp.basic.TextField
import com.ella.music.ui.player.PlayerLyricLayoutProfile
import com.ella.music.ui.player.isUltraWideLandscapePlayerLayout
import com.ella.music.ui.player.primaryScaleRangePercent
import com.ella.music.ui.player.primaryTextSizeRangeSp
import com.ella.music.ui.player.resolvePlayerLyricLayoutProfile
import com.ella.music.ui.player.secondaryScaleRangePercent
import com.ella.music.ui.player.secondaryTextSizeRangeSp
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.size
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerPreference

@Composable
internal fun SettingsLyricsSection(
    playerViewModel: PlayerViewModel?,
    highlightKey: String? = null,
    onNavigateToLyricPluginSources: () -> Unit = {}
) {
    SmallTitle(text = stringResource(R.string.settings_lyrics))
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val lyricLineBlacklist by settingsManager.lyricLineBlacklist.collectAsStateSeeded(initial = emptyList())
    val ignoreLyricHeaderTags by settingsManager.ignoreLyricHeaderTags.collectAsStateSeeded(initial = true)
    val hideLyricExtraInfo by settingsManager.hideLyricExtraInfo.collectAsStateSeeded(initial = true)
    val lyricOpeningTemplate by settingsManager.lyricOpeningTemplate.collectAsStateSeeded(initial = "")
    val lyricOpeningAsFallback by settingsManager.lyricOpeningAsFallback.collectAsStateSeeded(initial = false)
    val lyricShareLongPressEnabled by settingsManager.lyricShareLongPressEnabled.collectAsStateSeeded(initial = true)
    val lyricRainbowEnabled by settingsManager.lyricRainbowEnabled.collectAsStateSeeded(initial = false)
    val lyricSustainMotion by settingsManager.lyricSustainMotion.collectAsStateSeeded(initial = true)
    val lyricLineEndHoldMs by settingsManager.lyricLineEndHoldMs.collectAsStateSeeded(
        initial = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS
    )
    var previewHoldTick by remember(lyricLineEndHoldMs) {
        mutableIntStateOf(lyricLineEndHoldMsToSliderTick(lyricLineEndHoldMs))
    }
    val lyricHdrHighlightEnabled by settingsManager.lyricHdrHighlightEnabled.collectAsStateSeeded(initial = false)
    val lyricHdrBrightness by settingsManager.lyricHdrBrightness.collectAsStateSeeded(initial = SettingsManager.DEFAULT_LYRIC_HDR_BRIGHTNESS)
    val lyricWordSeekEnabled by settingsManager.lyricWordSeekEnabled.collectAsStateSeeded(initial = false)
    val lyricTouchFeedbackEnabled by settingsManager.lyricTouchFeedbackEnabled.collectAsStateSeeded(initial = false)
    val lyricPauseCurrentOnly by settingsManager.lyricPauseCurrentOnly.collectAsStateSeeded(initial = true)
    val immersiveLyricSwipe by settingsManager.playerImmersiveLyricSwipe.collectAsStateSeeded(initial = false)
    val lyricNonCurrentBlurPercent by settingsManager.lyricNonCurrentBlurPercent.collectAsStateSeeded(initial = 70)
    var showBlacklistSheet by remember { mutableStateOf(false) }
    var showLyricSizingSheet by remember { mutableStateOf(false) }
    var showPlayerMiniLyricsSheet by remember { mutableStateOf(false) }
    var showOpeningTemplateSheet by remember { mutableStateOf(false) }
    var showXiaomiSuperIslandSheet by remember { mutableStateOf(false) }
    val searchRequest = SettingsSearchFocus.request
    androidx.compose.runtime.LaunchedEffect(searchRequest?.token) {
        when (searchRequest?.sheet) {
            "sizing" -> showLyricSizingSheet = true
            "mini" -> showPlayerMiniLyricsSheet = true
            "island" -> showXiaomiSuperIslandSheet = true
        }
    }
    var blacklistDraft by remember(lyricLineBlacklist) { mutableStateOf(lyricLineBlacklist.joinToString("\n")) }
    var openingTemplateDraft by remember(lyricOpeningTemplate) { mutableStateOf(lyricOpeningTemplate) }

    SettingsCardGroup(
        highlight = highlightKey == "lyric_basic" ||
            highlightKey == "lyric_plugin_sources" ||
            highlightKey == "lyric_word_seek" ||
            highlightKey == "lyric_touch_feedback"
    ) {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_plugin_sources) {
            ArrowPreference(
                title = stringResource(R.string.settings_lyric_plugin_sources),
                summary = stringResource(R.string.settings_lyric_plugin_sources_summary),
                onClick = onNavigateToLyricPluginSources
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "lyric_basic") {
                SettingsPlayerLyricAlignmentPreference()
            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_player_mini_lyrics) {
            ArrowPreference(
                title = stringResource(R.string.settings_player_mini_lyrics),
                summary = stringResource(R.string.settings_player_mini_lyrics_summary),
                onClick = { showPlayerMiniLyricsSheet = true }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.player_lyric_style_settings) {
            ArrowPreference(
                title = stringResource(R.string.player_lyric_style_settings),
                summary = stringResource(R.string.settings_player_lyric_style_summary),
                onClick = { showLyricSizingSheet = true }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "lyric_word_seek") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_lyric_word_seek) {
                SwitchPreference(
                    title = stringResource(R.string.settings_lyric_word_seek),
                    summary = stringResource(R.string.settings_lyric_word_seek_summary),
                    checked = lyricWordSeekEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { settingsManager.setLyricWordSeekEnabled(enabled) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "lyric_touch_feedback") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_lyric_touch_feedback) {
                SwitchPreference(
                    title = stringResource(R.string.settings_lyric_touch_feedback),
                    summary = stringResource(R.string.settings_lyric_touch_feedback_summary),
                    checked = lyricTouchFeedbackEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { settingsManager.setLyricTouchFeedbackEnabled(enabled) }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_pause_current_only) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_pause_current_only),
                summary = stringResource(R.string.settings_lyric_pause_current_only_summary),
                checked = lyricPauseCurrentOnly,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricPauseCurrentOnly(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_immersive_lyric_swipe) {
            SwitchPreference(
                title = stringResource(R.string.settings_immersive_lyric_swipe),
                summary = stringResource(R.string.settings_immersive_lyric_swipe_summary),
                checked = immersiveLyricSwipe,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setPlayerImmersiveLyricSwipe(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_ignore_lyric_header_tags) {
            SwitchPreference(
                title = stringResource(R.string.settings_ignore_lyric_header_tags),
                summary = stringResource(R.string.settings_ignore_lyric_header_tags_summary),
                checked = ignoreLyricHeaderTags,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setIgnoreLyricHeaderTags(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_hide_lyric_extra_info) {
            SwitchPreference(
                title = stringResource(R.string.settings_hide_lyric_extra_info),
                summary = stringResource(R.string.settings_hide_lyric_extra_info_summary),
                checked = hideLyricExtraInfo,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setHideLyricExtraInfo(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_line_blacklist) {
            ArrowPreference(
                title = stringResource(R.string.settings_lyric_line_blacklist),
                summary = stringResource(R.string.settings_lyric_line_blacklist_summary, lyricLineBlacklist.size),
                onClick = {
                    blacklistDraft = lyricLineBlacklist.joinToString("\n")
                    showBlacklistSheet = true
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_opening_template) {
            ArrowPreference(
                title = stringResource(R.string.settings_lyric_opening_template),
                summary = lyricOpeningTemplate.ifBlank {
                    stringResource(R.string.settings_lyric_opening_template_summary)
                },
                onClick = {
                    openingTemplateDraft = lyricOpeningTemplate
                    showOpeningTemplateSheet = true
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_opening_as_fallback) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_opening_as_fallback),
                summary = stringResource(R.string.settings_lyric_opening_as_fallback_summary),
                checked = lyricOpeningAsFallback,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricOpeningAsFallback(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_share_long_press) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_share_long_press),
                summary = stringResource(R.string.settings_lyric_share_long_press_summary),
                checked = lyricShareLongPressEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricShareLongPressEnabled(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_rainbow) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_rainbow),
                summary = stringResource(R.string.settings_lyric_rainbow_summary),
                checked = lyricRainbowEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricRainbowEnabled(enabled) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_sustain_motion) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_sustain_motion),
                summary = stringResource(R.string.settings_lyric_sustain_motion_summary),
                checked = lyricSustainMotion,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricSustainMotion(enabled) }
                }
            )
            } // search-anchor:end

            val previewHoldMs = sliderTickToLyricLineEndHoldMs(previewHoldTick)
            val holdValueText = when {
                previewHoldMs == 0 -> stringResource(R.string.settings_lyric_line_end_hold_off)
                previewHoldMs < 0 -> stringResource(R.string.settings_lyric_line_end_hold_until_next)
                else -> stringResource(R.string.settings_lyric_line_end_hold_value, previewHoldMs)
            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_line_end_hold) {
            LineEndHoldSliderPreference(
                title = stringResource(R.string.settings_lyric_line_end_hold),
                summary = stringResource(R.string.settings_lyric_line_end_hold_summary),
                value = previewHoldTick.toFloat(),
                valueRange = 0f..LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK.toFloat(),
                steps = LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK - 1,
                valueText = holdValueText,
                onValueChange = { next ->
                    val tick = next.roundToInt().coerceIn(0, LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK)
                    previewHoldTick = tick
                    scope.launch {
                        settingsManager.setLyricLineEndHoldMs(sliderTickToLyricLineEndHoldMs(tick))
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_hdr_highlight) {
            SwitchPreference(
                title = stringResource(R.string.settings_lyric_hdr_highlight),
                summary = stringResource(R.string.settings_lyric_hdr_highlight_summary),
                checked = lyricHdrHighlightEnabled,
                onCheckedChange = { enabled ->
                    scope.launch { settingsManager.setLyricHdrHighlightEnabled(enabled) }
                }
            )
            } // search-anchor:end

            if (lyricHdrHighlightEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_lyric_hdr_brightness)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_lyric_hdr_brightness) {
                SettingsIntSliderPreference(
                    title = stringResource(R.string.settings_lyric_hdr_brightness),
                    summary = stringResource(R.string.settings_lyric_hdr_brightness_summary),
                    value = lyricHdrBrightness,
                    valueRange = SettingsManager.LYRIC_HDR_BRIGHTNESS_MIN..SettingsManager.LYRIC_HDR_BRIGHTNESS_MAX,
                    valueText = String.format(java.util.Locale.US, "%.1f×", lyricHdrBrightness / 10f),
                    steps = SettingsManager.LYRIC_HDR_BRIGHTNESS_MAX - SettingsManager.LYRIC_HDR_BRIGHTNESS_MIN - 1,
                    onValueChange = { value -> scope.launch { settingsManager.setLyricHdrBrightness(value) } }
                )
                } // search-anchor:end
            }

        }
    }

    EllaMiuixBottomSheet(
        show = showOpeningTemplateSheet,
        title = stringResource(R.string.settings_lyric_opening_template),
        enableNestedScroll = false,
        startAction = {
            IconButton(onClick = { showOpeningTemplateSheet = false }) {
                Icon(
                    imageVector = EllaIcons.Close,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        endAction = {
            IconButton(
                onClick = {
                    showOpeningTemplateSheet = false
                    scope.launch { settingsManager.setLyricOpeningTemplate(openingTemplateDraft) }
                }
            ) {
                Icon(
                    imageVector = EllaIcons.Ok,
                    contentDescription = stringResource(R.string.common_save),
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        onDismissRequest = { showOpeningTemplateSheet = false }
    ) {
        EllaMiuixSheetColumn(
            verticalPadding = 8.dp,
            spacing = 8.dp,
            showHandle = false
        ) {
            Text(
                text = stringResource(R.string.settings_lyric_opening_template_tokens),
                modifier = Modifier.padding(horizontal = 18.dp)
            )
            TextField(
                value = openingTemplateDraft,
                onValueChange = { openingTemplateDraft = it },
                label = stringResource(R.string.settings_lyric_opening_template_hint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    EllaMiuixBottomSheet(
        show = showLyricSizingSheet,
        title = stringResource(R.string.player_lyric_style_settings),
        onDismissRequest = { showLyricSizingSheet = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsPlayerLyricSizingControls(initialBlurPercent = lyricNonCurrentBlurPercent)
        }
    }

    EllaMiuixBottomSheet(
        show = showPlayerMiniLyricsSheet,
        title = stringResource(R.string.settings_player_mini_lyrics),
        onDismissRequest = { showPlayerMiniLyricsSheet = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsPlayerMiniLyricControls()
        }
    }

    SettingsCardGroup(
        highlight = highlightKey == "mini_lyrics" ||
            (highlightKey?.startsWith("mini_player") == true && highlightKey != "mini_player_long_press")
    ) {
        Column {
            SettingsMiniLyricsControls(highlightKey = highlightKey)
        }
    }

    SettingsCardGroup(highlight = highlightKey == "lyricon") {
        Column {
            SettingsLyriconControls(playerViewModel = playerViewModel, highlightKey = highlightKey)
        }
    }

    SettingsCardGroup(
        highlight = highlightKey == "live_update_lyric" || highlightKey == "vivo_atom_walkman_whitelist"
    ) {
        Column {
            SettingsLiveUpdateLyricControls(
                playerViewModel = playerViewModel,
                highlightKey = highlightKey,
                onOpenXiaomiSuperIslandSettings = { showXiaomiSuperIslandSheet = true }
            )
        }
    }

    EllaMiuixBottomSheet(
        show = showXiaomiSuperIslandSheet,
        title = stringResource(R.string.settings_xiaomi_super_island_custom),
        onDismissRequest = { showXiaomiSuperIslandSheet = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 650.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsXiaomiSuperIslandControls()
        }
    }

    SettingsCardGroup(highlight = highlightKey == "desktop_lyric") {
        Column {
            SettingsDesktopLyricControls(playerViewModel = playerViewModel, highlightKey = highlightKey)
        }
    }

    SettingsCardGroup(highlight = highlightKey == "lyric_output" || highlightKey == "coloros_lock_screen_lyric") {
        Column {
            SettingsLyricOutputControls(
                playerViewModel = playerViewModel,
                highlightKey = highlightKey
            )
        }
    }

    EllaMiuixBottomSheet(
        show = showBlacklistSheet,
        title = stringResource(R.string.settings_lyric_line_blacklist),
        enableNestedScroll = false,
        startAction = {
            IconButton(onClick = { showBlacklistSheet = false }) {
                Icon(
                    imageVector = EllaIcons.Close,
                    contentDescription = stringResource(R.string.common_cancel),
                    tint = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        endAction = {
            IconButton(
                onClick = {
                    showBlacklistSheet = false
                    scope.launch {
                        settingsManager.setLyricLineBlacklist(blacklistDraft.lineSequence().toList())
                    }
                }
            ) {
                Icon(
                    imageVector = EllaIcons.Ok,
                    contentDescription = stringResource(R.string.common_save),
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        },
        onDismissRequest = { showBlacklistSheet = false }
    ) {
        EllaMiuixSheetColumn(
            verticalPadding = 8.dp,
            spacing = 8.dp,
            showHandle = false
        ) {
            TextField(
                value = blacklistDraft,
                onValueChange = { blacklistDraft = it },
                label = stringResource(R.string.settings_lyric_line_blacklist_editor_hint),
                singleLine = false,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SettingsPlayerLyricSizingControls(initialBlurPercent: Int? = null) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val layoutProfile = remember(
        configuration.screenWidthDp,
        configuration.screenHeightDp,
        configuration.smallestScreenWidthDp
    ) {
        resolvePlayerLyricLayoutProfile(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp,
            smallestScreenWidthDp = configuration.smallestScreenWidthDp
        )
    }
    val ultraWideLandscape = remember(configuration.screenWidthDp, configuration.screenHeightDp) {
        isUltraWideLandscapePlayerLayout(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp
        )
    }
    val fontScaleRange = remember(layoutProfile, ultraWideLandscape) {
        layoutProfile.primaryScaleRangePercent(ultraWideLandscape)
    }
    val secondaryFontScaleRange = remember(layoutProfile, ultraWideLandscape) {
        layoutProfile.secondaryScaleRangePercent(ultraWideLandscape)
    }
    val primaryTextSizeRange = remember(layoutProfile) { layoutProfile.primaryTextSizeRangeSp() }
    val secondaryTextSizeRange = remember(layoutProfile) { layoutProfile.secondaryTextSizeRangeSp() }
    val lyricFontScale by settingsManager.lyricFontScale.collectAsStateSeeded(initial = 100)
    val lyricSecondaryFontScale by settingsManager.lyricSecondaryFontScale.collectAsStateSeeded(initial = 100)
    val lyricNonCurrentBlurPercent by settingsManager.lyricNonCurrentBlurPercent.collectAsStateSeeded(initial = initialBlurPercent ?: 70)
    val lyricUnsungOpacity by settingsManager.lyricUnsungOpacity.collectAsStateSeeded(initial = 36)
    val lyricPrimaryTextSize by when (layoutProfile) {
        PlayerLyricLayoutProfile.Compact -> settingsManager.lyricCompactPrimaryTextSize
            .collectAsStateSeeded(initial = SettingsManager.LYRIC_COMPACT_PRIMARY_TEXT_SIZE_DEFAULT_SP)
        PlayerLyricLayoutProfile.Wide -> settingsManager.lyricWidePrimaryTextSize
            .collectAsStateSeeded(initial = SettingsManager.LYRIC_WIDE_PRIMARY_TEXT_SIZE_DEFAULT_SP)
    }
    val lyricSecondaryTextSize by when (layoutProfile) {
        PlayerLyricLayoutProfile.Compact -> settingsManager.lyricCompactSecondaryTextSize
            .collectAsStateSeeded(initial = SettingsManager.LYRIC_COMPACT_SECONDARY_TEXT_SIZE_DEFAULT_SP)
        PlayerLyricLayoutProfile.Wide -> settingsManager.lyricWideSecondaryTextSize
            .collectAsStateSeeded(initial = SettingsManager.LYRIC_WIDE_SECONDARY_TEXT_SIZE_DEFAULT_SP)
    }
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_lyric_non_current_blur) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.settings_lyric_non_current_blur),
        summary = stringResource(R.string.settings_lyric_non_current_blur_summary),
        value = lyricNonCurrentBlurPercent,
        valueRange = 0..100,
        valueText = "$lyricNonCurrentBlurPercent%",
        onValueChange = { value ->
            scope.launch { settingsManager.setLyricNonCurrentBlurPercent(value) }
        }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_lyric_unsung_opacity) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.settings_lyric_unsung_opacity, lyricUnsungOpacity),
        summary = stringResource(R.string.settings_lyric_unsung_opacity_summary),
        value = lyricUnsungOpacity,
        valueRange = 0..100,
        valueText = "${lyricUnsungOpacity.coerceIn(0, 100)}%",
        onValueChange = { value ->
            scope.launch { settingsManager.setLyricUnsungOpacity(value) }
        }
    )
    } // search-anchor:end

    // #781: player-side lyric display overrides (position/alignment/opacity/faux timing).
    PlayerLyricDisplayPreferences()

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_font_scale) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_font_scale),
        summary = stringResource(
            R.string.settings_lyric_scale_summary,
            fontScaleRange.first,
            fontScaleRange.last
        ),
        value = lyricFontScale.coerceIn(fontScaleRange),
        valueRange = fontScaleRange,
        valueText = "${lyricFontScale.coerceIn(fontScaleRange)}%",
        onValueChange = { value ->
            scope.launch { settingsManager.setLyricFontScale(value) }
        }
    )
    } // search-anchor:end

    val backgroundTextSize by (if (layoutProfile == PlayerLyricLayoutProfile.Wide)
        settingsManager.lyricWideBackgroundTextSize else settingsManager.lyricCompactBackgroundTextSize)
        .collectAsStateSeeded(initial = lyricSecondaryTextSize)
    val pronunciationWordAligned by settingsManager.lyricPronunciationWordAligned.collectAsStateSeeded(initial = false)
        // search-anchor:start
        SettingsSearchAnchor(R.string.settings_lyric_background_font_size) {
        SettingsIntSliderPreference(
            title = stringResource(R.string.settings_lyric_background_font_size),
            summary = stringResource(R.string.settings_lyric_font_size_summary, 8, 96),
            value = backgroundTextSize, valueRange = 8..96, valueText = "${backgroundTextSize}sp",
            onValueChange = { value -> scope.launch {
                if (layoutProfile == PlayerLyricLayoutProfile.Wide) settingsManager.setLyricWideBackgroundTextSize(value)
                else settingsManager.setLyricCompactBackgroundTextSize(value)
            } }
        )
        } // search-anchor:end
        // search-anchor:start
        SettingsSearchAnchor(R.string.settings_lyric_pronunciation_word_aligned) {
        SwitchPreference(
            title = stringResource(R.string.settings_lyric_pronunciation_word_aligned),
            checked = pronunciationWordAligned,
            onCheckedChange = { enabled -> scope.launch { settingsManager.setLyricPronunciationWordAligned(enabled) } }
        )
        } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_font_size) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_font_size),
        summary = stringResource(
            R.string.settings_lyric_font_size_summary,
            primaryTextSizeRange.first,
            primaryTextSizeRange.last
        ),
        value = lyricPrimaryTextSize.coerceIn(primaryTextSizeRange),
        valueRange = primaryTextSizeRange,
        valueText = "${lyricPrimaryTextSize.coerceIn(primaryTextSizeRange)}sp",
        onValueChange = { value ->
            scope.launch {
                when (layoutProfile) {
                    PlayerLyricLayoutProfile.Compact -> settingsManager.setLyricCompactPrimaryTextSize(value)
                    PlayerLyricLayoutProfile.Wide -> settingsManager.setLyricWidePrimaryTextSize(value)
                }
            }
        }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_secondary_font_scale) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_secondary_font_scale),
        summary = stringResource(
            R.string.settings_lyric_scale_summary,
            secondaryFontScaleRange.first,
            secondaryFontScaleRange.last
        ),
        value = lyricSecondaryFontScale.coerceIn(secondaryFontScaleRange),
        valueRange = secondaryFontScaleRange,
        valueText = "${lyricSecondaryFontScale.coerceIn(secondaryFontScaleRange)}%",
        onValueChange = { value ->
            scope.launch { settingsManager.setLyricSecondaryFontScale(value) }
        }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_secondary_font_size) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_secondary_font_size),
        summary = stringResource(
            R.string.settings_lyric_font_size_summary,
            secondaryTextSizeRange.first,
            secondaryTextSizeRange.last
        ),
        value = lyricSecondaryTextSize.coerceIn(secondaryTextSizeRange),
        valueRange = secondaryTextSizeRange,
        valueText = "${lyricSecondaryTextSize.coerceIn(secondaryTextSizeRange)}sp",
        onValueChange = { value ->
            scope.launch {
                when (layoutProfile) {
                    PlayerLyricLayoutProfile.Compact -> settingsManager.setLyricCompactSecondaryTextSize(value)
                    PlayerLyricLayoutProfile.Wide -> settingsManager.setLyricWideSecondaryTextSize(value)
                }
            }
        }
    )
    } // search-anchor:end

}

/**
 * #781 player-side lyric display overrides (`player_lyric_*`). Shared between this settings
 * page's sizing sheet and the player's 更多操作-歌词显示 sheet, so both entry points edit the
 * same DataStore keys — mirroring the desktop_lyric_* family for the overlay.
 */
@Composable
internal fun PlayerLyricDisplayPreferences() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val focusPosition by settingsManager.playerLyricFocusPosition
        .collectAsStateSeeded(initial = SettingsManager.DEFAULT_PLAYER_LYRIC_FOCUS_POSITION)
    val blockAlign by settingsManager.playerLyricBlockAlign
        .collectAsStateSeeded(initial = SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP)
    val unsungOpacity by settingsManager.playerLyricUnsungOpacity
        .collectAsStateSeeded(initial = SettingsManager.DEFAULT_PLAYER_LYRIC_UNSUNG_OPACITY)
    val dimmedOpacity by settingsManager.playerLyricDimmedOpacity
        .collectAsStateSeeded(initial = SettingsManager.DEFAULT_PLAYER_LYRIC_DIMMED_OPACITY)
    val fauxWordTiming by settingsManager.playerLyricFauxWordTiming.collectAsStateSeeded(initial = false)
    val blockAlignEntries = listOf(
        DropdownItem(title = stringResource(R.string.settings_player_lyric_block_align_top)),
        DropdownItem(title = stringResource(R.string.settings_status_align_center)),
        DropdownItem(title = stringResource(R.string.settings_player_lyric_block_align_bottom)),
        DropdownItem(title = stringResource(R.string.settings_player_lyric_block_align_primary))
    )
    // Drag previews keep the slider smooth while the ten-thousandths value lands in DataStore.
    var previewFocusPosition by remember(focusPosition) { mutableStateOf(focusPosition / 100f) }
    var previewUnsungOpacity by remember(unsungOpacity) { mutableStateOf(unsungOpacity / 10f) }
    var previewDimmedOpacity by remember(dimmedOpacity) { mutableStateOf(dimmedOpacity / 10f) }
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_focus_position) {
    SettingsFloatSliderPreference(
        title = stringResource(R.string.settings_player_lyric_focus_position),
        summary = stringResource(R.string.settings_player_lyric_focus_position_summary),
        value = previewFocusPosition,
        valueRange = 0f..100f,
        steps = 0,
        decimalPlaces = 2,
        valueText = String.format(java.util.Locale.US, "%.2f%%", previewFocusPosition),
        onValueChange = { value ->
            previewFocusPosition = value
            scope.launch {
                settingsManager.setPlayerLyricFocusPosition((value * 100f).roundToInt())
            }
        }
    )
    } // search-anchor:end
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_block_align) {
    EllaSpinnerPreference(
        title = stringResource(R.string.settings_player_lyric_block_align),
        summary = stringResource(R.string.settings_player_lyric_block_align_summary),
        items = blockAlignEntries,
        selectedIndex = blockAlign.coerceIn(
            SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_TOP,
            SettingsManager.PLAYER_LYRIC_BLOCK_ALIGN_MAIN
        ),
        onSelectedIndexChange = { index ->
            scope.launch { settingsManager.setPlayerLyricBlockAlign(index) }
        }
    )
    } // search-anchor:end
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_unsung_opacity) {
    SettingsFloatSliderPreference(
        title = stringResource(R.string.settings_player_lyric_unsung_opacity),
        summary = stringResource(R.string.settings_player_lyric_unsung_opacity_summary),
        value = previewUnsungOpacity,
        valueRange = 0f..100f,
        steps = 0,
        decimalPlaces = 1,
        valueText = String.format(java.util.Locale.US, "%.1f%%", previewUnsungOpacity),
        onValueChange = { value ->
            previewUnsungOpacity = value
            scope.launch { settingsManager.setPlayerLyricUnsungOpacity((value * 10f).roundToInt()) }
        }
    )
    } // search-anchor:end
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_dimmed_opacity) {
    SettingsFloatSliderPreference(
        title = stringResource(R.string.settings_player_lyric_dimmed_opacity),
        summary = stringResource(R.string.settings_player_lyric_dimmed_opacity_summary),
        value = previewDimmedOpacity,
        valueRange = 0f..100f,
        steps = 0,
        decimalPlaces = 1,
        valueText = String.format(java.util.Locale.US, "%.1f%%", previewDimmedOpacity),
        onValueChange = { value ->
            previewDimmedOpacity = value
            scope.launch { settingsManager.setPlayerLyricDimmedOpacity((value * 10f).roundToInt()) }
        }
    )
    } // search-anchor:end
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_faux_word_timing) {
    SwitchPreference(
        title = stringResource(R.string.settings_player_lyric_faux_word_timing),
        summary = stringResource(R.string.settings_player_lyric_faux_word_timing_summary),
        checked = fauxWordTiming,
        onCheckedChange = { enabled ->
            scope.launch { settingsManager.setPlayerLyricFauxWordTiming(enabled) }
        }
    )
    } // search-anchor:end
}

@Composable
internal fun SettingsPlayerMiniLyricControls() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val scale by settingsManager.playerMiniLyricScale.collectAsStateSeeded(initial = 100)
    val primarySize by settingsManager.playerMiniLyricPrimarySize.collectAsStateSeeded(initial = 19)
    val secondarySize by settingsManager.playerMiniLyricSecondarySize.collectAsStateSeeded(initial = 14)
    val lineSpacing by settingsManager.playerMiniLyricLineSpacing.collectAsStateSeeded(initial = 7)
    val textAlign by settingsManager.playerMiniLyricTextAlign.collectAsStateSeeded(initial = 0)
    val alignLabels = listOf(
        stringResource(R.string.settings_status_align_left),
        stringResource(R.string.settings_status_align_center),
        stringResource(R.string.settings_status_align_right)
    )
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_text_align) {
    EllaSpinnerPreference(
        title = stringResource(R.string.settings_player_lyric_text_align),
        summary = stringResource(R.string.settings_player_lyric_text_align_summary),
        items = alignLabels.map { DropdownItem(title = it) },
        selectedIndex = textAlign.coerceIn(0, 2),
        onSelectedIndexChange = { value ->
            scope.launch { settingsManager.setPlayerMiniLyricTextAlign(value) }
        }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_font_scale) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_font_scale),
        summary = stringResource(R.string.settings_player_mini_lyrics_scale_summary),
        value = scale,
        valueRange = 50..150,
        valueText = "$scale%",
        onValueChange = { value -> scope.launch { settingsManager.setPlayerMiniLyricScale(value) } }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_font_size) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_font_size),
        summary = stringResource(R.string.settings_lyric_font_size_summary, 12, 32),
        value = primarySize,
        valueRange = 12..32,
        valueText = "${primarySize}sp",
        onValueChange = { value -> scope.launch { settingsManager.setPlayerMiniLyricPrimarySize(value) } }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.player_lyric_secondary_font_size) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.player_lyric_secondary_font_size),
        summary = stringResource(R.string.settings_lyric_font_size_summary, 10, 28),
        value = secondarySize,
        valueRange = 10..28,
        valueText = "${secondarySize}sp",
        onValueChange = { value -> scope.launch { settingsManager.setPlayerMiniLyricSecondarySize(value) } }
    )
    } // search-anchor:end

    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_mini_lyrics_line_spacing) {
    SettingsIntSliderPreference(
        title = stringResource(R.string.settings_player_mini_lyrics_line_spacing),
        summary = stringResource(R.string.settings_player_mini_lyrics_line_spacing_summary),
        value = lineSpacing,
        valueRange = 0..24,
        valueText = "${lineSpacing}dp",
        onValueChange = { value -> scope.launch { settingsManager.setPlayerMiniLyricLineSpacing(value) } }
    )
    } // search-anchor:end

}

@Composable
private fun SettingsPlayerLyricAlignmentPreference() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val playerLyricTextAlign by settingsManager.playerLyricTextAlign.collectAsStateSeeded(initial = SettingsManager.PLAYER_LYRIC_ALIGN_LEFT)
    val labels = listOf(
        stringResource(R.string.settings_status_align_left),
        stringResource(R.string.settings_status_align_center),
        stringResource(R.string.settings_status_align_right)
    )
    val entries = remember(labels) {
        labels.map { DropdownItem(title = it) }
    }
    // search-anchor:start
    SettingsSearchAnchor(R.string.settings_player_lyric_text_align) {
    EllaSpinnerPreference(
        title = stringResource(R.string.settings_player_lyric_text_align),
        summary = stringResource(R.string.settings_player_lyric_text_align_summary),
        items = entries,
        selectedIndex = playerLyricTextAlign.coerceIn(0, 2),
        onSelectedIndexChange = { index ->
            scope.launch { settingsManager.setPlayerLyricTextAlign(index) }
        }
    )
    } // search-anchor:end

}

@Composable
private fun LineEndHoldSliderPreference(
    title: String,
    summary: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = valueText,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = summary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))
        Slider(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            valueRange = valueRange,
            steps = steps,
            showKeyPoints = false
        )
    }
}

private const val LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK =
    SettingsManager.LYRIC_LINE_END_HOLD_MAX_MS / SettingsManager.LYRIC_LINE_END_HOLD_STEP_MS + 1

private fun lyricLineEndHoldMsToSliderTick(holdMs: Int): Int = when {
    holdMs < 0 -> LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK
    holdMs == 0 -> 0
    else -> holdMs.coerceIn(
        SettingsManager.LYRIC_LINE_END_HOLD_STEP_MS,
        SettingsManager.LYRIC_LINE_END_HOLD_MAX_MS
    ) / SettingsManager.LYRIC_LINE_END_HOLD_STEP_MS
}

private fun sliderTickToLyricLineEndHoldMs(tick: Int): Int = when {
    tick <= 0 -> 0
    tick >= LYRIC_LINE_END_HOLD_SLIDER_MAX_TICK -> SettingsManager.LYRIC_LINE_END_HOLD_INFINITE_MS
    else -> tick * SettingsManager.LYRIC_LINE_END_HOLD_STEP_MS
}
