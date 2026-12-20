package com.ella.music.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.DesktopLyricSettings
import com.ella.music.data.SettingsManager
import com.ella.music.player.DesktopLyricService
import com.ella.music.player.desktopLyricOutlineColor
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.player.LocalLyricTextOutline
import com.ella.music.ui.player.LyricAuxiliaryText
import com.ella.music.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ColorPicker
import top.yukonga.miuix.kmp.basic.ColorSpace
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerPreference
import com.ella.music.ui.components.toast

@Composable
internal fun SettingsDesktopLyricControls(
    playerViewModel: PlayerViewModel?,
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val desktopLyricEnabled by settingsManager.desktopLyricEnabled.collectSettingsState(initialValue = false)
    val desktopLyricWordLift by settingsManager.desktopLyricWordLift.collectSettingsState(initialValue = true)
    val desktopLyricFauxWordTiming by settingsManager.desktopLyricFauxWordTiming.collectSettingsState(initialValue = false)
    val desktopLyricStyle by settingsManager.desktopLyricStyle
        .collectSettingsState(initialValue = DesktopLyricSettings.STYLE_CLASSIC)
    val desktopLyricHideWhenPaused by settingsManager.desktopLyricHideWhenPaused.collectSettingsState(initialValue = false)
    val desktopLyricHideInLandscape by settingsManager.desktopLyricHideInLandscape.collectSettingsState(initialValue = false)
    val desktopLyricHideOnPlayerPage by settingsManager.desktopLyricHideOnPlayerPage.collectSettingsState(initialValue = false)
    val desktopLyricHideOnLyricsPage by settingsManager.desktopLyricHideOnLyricsPage.collectSettingsState(initialValue = false)
    val desktopLyricStatusBarMode by settingsManager.desktopLyricStatusBarMode.collectSettingsState(initialValue = false)
    val desktopLyricStatusBarHideWhenPaused by settingsManager.desktopLyricStatusBarHideWhenPaused.collectSettingsState(initialValue = false)
    val desktopLyricStatusBarHideInLandscape by settingsManager.desktopLyricStatusBarHideInLandscape.collectSettingsState(initialValue = false)
    val desktopLyricWidth by settingsManager.desktopLyricWidth.collectSettingsState(initialValue = 72)
    val desktopLyricStatusBarTopOffset by settingsManager.desktopLyricStatusBarTopOffset.collectSettingsState(initialValue = 16)
    val desktopLyricStatusBarPosition by settingsManager.desktopLyricStatusBarPosition.collectSettingsState(initialValue = SettingsManager.DESKTOP_LYRIC_STATUS_POSITION_CENTER)
    val desktopLyricStatusBarWidth by settingsManager.desktopLyricStatusBarWidth.collectSettingsState(initialValue = 72)
    val desktopLyricStatusBarXOffset by settingsManager.desktopLyricStatusBarXOffset.collectSettingsState(initialValue = 0)
    val desktopLyricStatusBarTextAlign by settingsManager.desktopLyricStatusBarTextAlign.collectSettingsState(initialValue = SettingsManager.DESKTOP_LYRIC_STATUS_ALIGN_LEFT)
    val desktopLyricStatusBarVerticalAlign by settingsManager.desktopLyricStatusBarVerticalAlign.collectSettingsState(initialValue = SettingsManager.DESKTOP_LYRIC_STATUS_VERTICAL_TOP)
    val desktopLyricStatusBarSecondary by settingsManager.desktopLyricStatusBarSecondary.collectSettingsState(initialValue = SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_OFF)
    val desktopLyricStatusBarSecondaryOpacity by settingsManager.desktopLyricStatusBarSecondaryOpacity.collectSettingsState(initialValue = 67)
    val desktopLyricStatusBarMergeSecondary by settingsManager.desktopLyricStatusBarMergeSecondary.collectSettingsState(initialValue = false)
    val desktopLyricStatusBarFontScale by settingsManager.desktopLyricStatusBarFontScale.collectSettingsState(initialValue = 100)
    val desktopLyricStatusBarTranslationScale by settingsManager.desktopLyricStatusBarTranslationScale.collectSettingsState(initialValue = 90)
    val desktopLyricStatusBarOpacity by settingsManager.desktopLyricStatusBarOpacity.collectSettingsState(initialValue = 100)
    val desktopLyricLocked by settingsManager.desktopLyricLocked.collectSettingsState(initialValue = false)
    val desktopLyricFontScale by settingsManager.desktopLyricFontScale.collectSettingsState(initialValue = 100)
    val desktopLyricTranslationScale by settingsManager.desktopLyricTranslationScale.collectSettingsState(initialValue = 110)
    val desktopLyricOpacity by settingsManager.desktopLyricOpacity.collectSettingsState(initialValue = 100)
    val desktopLyricCurrentLinePosition by settingsManager.desktopLyricCurrentLinePosition
        .collectSettingsState(initialValue = SettingsManager.DESKTOP_LYRIC_LINE_POSITION_CENTER)
    val desktopLyricUnsungOpacityTenths by settingsManager.desktopLyricUnsungOpacityTenths
        .collectSettingsState(initialValue = -1)
    val sharedLyricUnsungOpacity by settingsManager.lyricUnsungOpacity
        .collectSettingsState(initialValue = 36)
    val desktopLyricTextColor by settingsManager.desktopLyricTextColor.collectSettingsState(initialValue = -1)
    val desktopLyricGlowEnabled by settingsManager.desktopLyricGlowEnabled.collectSettingsState(initialValue = false)
    val desktopLyricGlowRadiusTenths by settingsManager.desktopLyricGlowRadiusTenths
        .collectSettingsState(initialValue = 1000)
    val desktopLyricOutlineEnabled by settingsManager.desktopLyricOutlineEnabled.collectSettingsState(initialValue = false)
    val outlineColor by settingsManager.desktopLyricOutlineColor.collectSettingsState(initialValue = DesktopLyricSettings.AUTO_OUTLINE)
    val desktopLyricBackgroundMode by settingsManager.desktopLyricBackgroundMode.collectSettingsState(initialValue = 0)
    val desktopLyricBackgroundOpacity by settingsManager.desktopLyricBackgroundOpacity.collectSettingsState(initialValue = 58)
    val desktopLyricSyncCoverContentColor by settingsManager.desktopLyricSyncCoverContentColor
        .collectSettingsState(initialValue = false)
    val activeLyricFontScale = if (desktopLyricStatusBarMode) desktopLyricStatusBarFontScale else desktopLyricFontScale
    val activeLyricTranslationScale = if (desktopLyricStatusBarMode) desktopLyricStatusBarTranslationScale else desktopLyricTranslationScale
    val activeLyricOpacity = if (desktopLyricStatusBarMode) desktopLyricStatusBarOpacity else desktopLyricOpacity
    // Status-bar lyrics share the desktop lyric primary color. The status-bar-specific key is
    // retained only for backup compatibility with older installations.
    val activeLyricTextColor = desktopLyricTextColor
    val desktopLyricColorPresets = listOf(
        stringResource(R.string.settings_color_white) to android.graphics.Color.WHITE,
        stringResource(R.string.settings_color_silver_gray) to android.graphics.Color.rgb(191, 191, 191),
        stringResource(R.string.settings_color_light_blue) to android.graphics.Color.rgb(145, 205, 255),
        stringResource(R.string.settings_color_sky_blue) to android.graphics.Color.rgb(3, 169, 244),
        stringResource(R.string.settings_color_soft_pink) to android.graphics.Color.rgb(255, 188, 214),
        stringResource(R.string.settings_color_mint_green) to android.graphics.Color.rgb(166, 235, 203),
        stringResource(R.string.settings_color_neon_green) to android.graphics.Color.rgb(26, 201, 125),
        stringResource(R.string.settings_color_light_purple) to android.graphics.Color.rgb(179, 136, 255),
        stringResource(R.string.settings_color_soft_red) to android.graphics.Color.rgb(255, 112, 112),
        stringResource(R.string.settings_color_warm_yellow) to android.graphics.Color.rgb(255, 224, 150),
        stringResource(R.string.settings_color_orange) to android.graphics.Color.rgb(255, 87, 34)
    )
    val desktopLyricColorEntries = remember(desktopLyricColorPresets) {
        desktopLyricColorPresets.map { DropdownItem(title = it.first) }
    }
    val desktopLyricBackgroundLabels = listOf(
        stringResource(R.string.settings_desktop_lyric_background_off),
        stringResource(R.string.settings_desktop_lyric_background_black),
        stringResource(R.string.settings_desktop_lyric_background_gray)
    )
    val desktopLyricBackgroundEntries = remember(desktopLyricBackgroundLabels) {
        desktopLyricBackgroundLabels.map { DropdownItem(title = it) }
    }
    // #815 ⑥-③: classic row + the poster wall's 凝彩 / 绘光 / 商籁 scenes. The scene names
    // carry their own keys in every locale (the poster-wall keys only exist in a few).
    val desktopLyricStyleLabels = listOf(
        stringResource(R.string.settings_desktop_lyric_style_classic),
        stringResource(R.string.settings_desktop_lyric_style_color_field),
        stringResource(R.string.settings_desktop_lyric_style_glow),
        stringResource(R.string.settings_desktop_lyric_style_sonnet)
    )
    val desktopLyricStyleEntries = remember(desktopLyricStyleLabels) {
        desktopLyricStyleLabels.map { DropdownItem(title = it) }
    }
    val selectedDesktopLyricColorIndex =
        desktopLyricColorPresets.indexOfFirst { it.second == activeLyricTextColor }.takeIf { it >= 0 } ?: 0
    var showColorPickerSheet by remember { mutableStateOf(false) }
    var editingOutline by remember { mutableStateOf(false) }
    val statusLyricPositionLeft = stringResource(R.string.settings_status_position_left)
    val statusLyricPositionCenter = stringResource(R.string.settings_status_position_center)
    val statusLyricPositionRight = stringResource(R.string.settings_status_position_right)
    val statusLyricPositionLabels = remember(
        statusLyricPositionLeft,
        statusLyricPositionCenter,
        statusLyricPositionRight
    ) {
        listOf(statusLyricPositionLeft, statusLyricPositionCenter, statusLyricPositionRight)
    }
    val statusLyricPositionEntries = remember(statusLyricPositionLabels) {
        statusLyricPositionLabels.map { DropdownItem(title = it) }
    }
    val statusLyricTextAlignLabels = listOf(
        stringResource(R.string.settings_status_align_left),
        stringResource(R.string.settings_status_align_center),
        stringResource(R.string.settings_status_align_right)
    )
    val statusLyricTextAlignEntries = remember(statusLyricTextAlignLabels) {
        statusLyricTextAlignLabels.map { DropdownItem(title = it) }
    }
    val statusLyricVerticalAlignLabels = listOf(
        stringResource(R.string.settings_status_vertical_top),
        stringResource(R.string.settings_status_vertical_center),
        stringResource(R.string.settings_status_vertical_bottom)
    )
    val statusLyricVerticalAlignEntries = remember(statusLyricVerticalAlignLabels) {
        statusLyricVerticalAlignLabels.map { DropdownItem(title = it) }
    }
    // #781: the floating lyric position spinner gains a fourth "main lyric anchor" option;
    // keep it on a separate list so the status-bar vertical-align spinner stays at 3 choices.
    val desktopLyricLinePositionLabels = listOf(
        stringResource(R.string.settings_status_vertical_top),
        stringResource(R.string.settings_status_vertical_center),
        stringResource(R.string.settings_status_vertical_bottom),
        stringResource(R.string.settings_desktop_lyric_line_position_main)
    )
    val desktopLyricLinePositionEntries = remember(desktopLyricLinePositionLabels) {
        desktopLyricLinePositionLabels.map { DropdownItem(title = it) }
    }
    val statusLyricSecondaryLabels = listOf(
        stringResource(R.string.settings_status_secondary_off),
        stringResource(R.string.settings_status_secondary_translation),
        stringResource(R.string.settings_status_secondary_pronunciation)
    )
    val statusLyricSecondaryEntries = remember(statusLyricSecondaryLabels) {
        statusLyricSecondaryLabels.map { DropdownItem(title = it) }
    }

    fun applyDesktopLyricSettings() {
        context.startService(
            Intent(context, DesktopLyricService::class.java)
                .setAction(DesktopLyricService.ACTION_APPLY_SETTINGS)
        )
        playerViewModel?.applyDesktopLyricSettings()
    }

    SettingsFocusAnchor(active = highlightKey == "desktop_lyric") {
        // search-anchor:start
        SettingsSearchAnchor(R.string.settings_enable_desktop_lyric) {
        SwitchPreference(
            title = stringResource(R.string.settings_enable_desktop_lyric),
            summary = stringResource(R.string.settings_enable_desktop_lyric_summary),
            checked = desktopLyricEnabled,
            onCheckedChange = { enabled ->
                if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                    context.toast(R.string.desktop_lyric_overlay_permission_required)
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                } else {
                    playerViewModel?.setDesktopLyricEnabled(enabled)
                        ?: scope.launch { settingsManager.setDesktopLyricEnabled(enabled) }
                }
            }
        )
        } // search-anchor:end

    }

    if (desktopLyricEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_word_lift, R.string.settings_desktop_lyric_faux_word_timing, R.string.settings_desktop_lyric_style, R.string.desktop_lyric_status_bar_mode, R.string.settings_status_lyric_hide_when_paused, R.string.settings_status_lyric_hide_in_landscape, R.string.settings_status_lyric_top_offset_value, R.string.settings_status_bar_lyric_position, R.string.settings_status_lyric_width_value, R.string.settings_status_lyric_x_offset_value, R.string.settings_status_bar_lyric_text_align, R.string.settings_status_bar_lyric_vertical_align, R.string.settings_status_bar_lyric_secondary, R.string.settings_status_lyric_secondary_opacity_value, R.string.settings_status_lyric_merge_secondary, R.string.settings_floating_lyric_hide_when_paused, R.string.settings_desktop_lyric_hide_in_landscape, R.string.settings_desktop_lyric_width_value, R.string.settings_desktop_lyric_line_position, R.string.settings_desktop_lyric_unsung_opacity_override, R.string.settings_desktop_lyric_unsung_opacity, R.string.settings_lock_desktop_lyric, R.string.desktop_lyric_reset_position, R.string.settings_desktop_lyric_hide_on_player_page, R.string.settings_desktop_lyric_hide_on_lyrics_page, R.string.settings_desktop_lyric_sync_cover_content_color, R.string.settings_desktop_lyric_glow, R.string.settings_desktop_lyric_glow_radius, R.string.settings_desktop_lyric_outline, R.string.settings_desktop_lyric_outline_color, R.string.settings_desktop_lyric_background, R.string.settings_desktop_lyric_background_opacity, R.string.settings_desktop_lyric_color, R.string.common_custom)) {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_word_lift) {
            SwitchPreference(
                title = stringResource(R.string.settings_desktop_lyric_word_lift),
                summary = stringResource(R.string.settings_desktop_lyric_word_lift_summary),
                checked = desktopLyricWordLift,
                onCheckedChange = { enabled -> scope.launch { settingsManager.setDesktopLyricWordLift(enabled) } }
            )
            } // search-anchor:end

            // #815.4: 「逐行歌词逐字化」 for the overlay, mirroring the player-page option.
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_faux_word_timing) {
            SwitchPreference(
                title = stringResource(R.string.settings_desktop_lyric_faux_word_timing),
                summary = stringResource(R.string.settings_desktop_lyric_faux_word_timing_summary),
                checked = desktopLyricFauxWordTiming,
                onCheckedChange = { enabled ->
                    scope.launch {
                        settingsManager.setDesktopLyricFauxWordTiming(enabled)
                        applyDesktopLyricSettings()
                    }
                }
            )
            } // search-anchor:end

            // #815 ⑥-③: floating lyric visual style — the classic karaoke row, or one of the
            // poster wall's highlight full-screen scenes (凝彩 / 绘光 / 商籁) reproduced on the overlay.
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_style) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_desktop_lyric_style),
                summary = desktopLyricStyleLabels.getOrElse(desktopLyricStyle) {
                    desktopLyricStyleLabels.first()
                },
                items = desktopLyricStyleEntries,
                selectedIndex = desktopLyricStyle.coerceIn(
                    DesktopLyricSettings.STYLE_CLASSIC, DesktopLyricSettings.STYLE_MAX
                ),
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setDesktopLyricStyle(index)
                        applyDesktopLyricSettings()
                    }
                }
            )
            } // search-anchor:end

        // search-anchor:start
        SettingsSearchAnchor(R.string.desktop_lyric_status_bar_mode) {
        SwitchPreference(
            title = stringResource(R.string.desktop_lyric_status_bar_mode),
            summary = stringResource(R.string.desktop_lyric_status_bar_mode_summary),
            checked = desktopLyricStatusBarMode,
            onCheckedChange = { enabled ->
                scope.launch {
                    settingsManager.setDesktopLyricStatusBarMode(enabled)
                    if (enabled) settingsManager.resetDesktopLyricPosition()
                    applyDesktopLyricSettings()
                }
            }
        )
        } // search-anchor:end


        if (desktopLyricStatusBarMode) {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_status_lyric_hide_when_paused) {
            SwitchPreference(
                title = stringResource(R.string.settings_status_lyric_hide_when_paused),
                        summary = stringResource(R.string.settings_status_lyric_hide_when_paused_summary),
                        checked = desktopLyricStatusBarHideWhenPaused,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarHideWhenPaused(enabled)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
            } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_lyric_hide_in_landscape) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_status_lyric_hide_in_landscape),
                        summary = stringResource(R.string.settings_status_lyric_hide_in_landscape_summary),
                        checked = desktopLyricStatusBarHideInLandscape,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarHideInLandscape(enabled)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_lyric_top_offset_value) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_status_lyric_top_offset_value, desktopLyricStatusBarTopOffset),
                        summary = stringResource(R.string.settings_status_lyric_top_offset_summary),
                        value = desktopLyricStatusBarTopOffset,
                        valueRange = 0..120,
                        valueText = "${desktopLyricStatusBarTopOffset.coerceIn(0, 120)}dp",
                        onValueChange = { offset ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarTopOffset(offset)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_bar_lyric_position) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_status_bar_lyric_position),
                        summary = stringResource(R.string.settings_status_bar_lyric_position_summary),
                        items = statusLyricPositionEntries,
                        selectedIndex = desktopLyricStatusBarPosition.coerceIn(0, 2),
                        onSelectedIndexChange = { index ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarPosition(index)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_lyric_width_value) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_status_lyric_width_value, desktopLyricStatusBarWidth),
                        summary = stringResource(R.string.settings_status_lyric_width_summary),
                        value = desktopLyricStatusBarWidth,
                        valueRange = DesktopLyricSettings.MIN_WIDTH_PERCENT..DesktopLyricSettings.MAX_WIDTH_PERCENT,
                        valueText = "${desktopLyricStatusBarWidth.coerceIn(DesktopLyricSettings.MIN_WIDTH_PERCENT, DesktopLyricSettings.MAX_WIDTH_PERCENT)}%",
                        onValueChange = { width ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarWidth(width)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_lyric_x_offset_value) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_status_lyric_x_offset_value, desktopLyricStatusBarXOffset),
                        summary = stringResource(R.string.settings_status_lyric_x_offset_summary),
                        value = desktopLyricStatusBarXOffset,
                        valueRange = -640..640,
                        valueText = "${desktopLyricStatusBarXOffset.coerceIn(-640, 640)}dp",
                        onValueChange = { offset ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarXOffset(offset)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_bar_lyric_text_align) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_status_bar_lyric_text_align),
                        summary = stringResource(R.string.settings_status_bar_lyric_text_align_summary),
                        items = statusLyricTextAlignEntries,
                        selectedIndex = desktopLyricStatusBarTextAlign.coerceIn(0, 2),
                        onSelectedIndexChange = { index ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarTextAlign(index)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_bar_lyric_vertical_align) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_status_bar_lyric_vertical_align),
                        summary = stringResource(R.string.settings_status_bar_lyric_vertical_align_summary),
                        items = statusLyricVerticalAlignEntries,
                        selectedIndex = desktopLyricStatusBarVerticalAlign.coerceIn(0, 2),
                        onSelectedIndexChange = { index ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarVerticalAlign(index)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_status_bar_lyric_secondary) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_status_bar_lyric_secondary),
                        summary = stringResource(R.string.settings_status_bar_lyric_secondary_summary),
                        items = statusLyricSecondaryEntries,
                        selectedIndex = desktopLyricStatusBarSecondary.coerceIn(0, 2),
                        onSelectedIndexChange = { index ->
                            scope.launch {
                                settingsManager.setDesktopLyricStatusBarSecondary(index)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end


                    if (desktopLyricStatusBarSecondary != SettingsManager.DESKTOP_LYRIC_STATUS_SECONDARY_OFF /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_status_lyric_secondary_opacity_value, R.string.settings_status_lyric_merge_secondary)) {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_status_lyric_secondary_opacity_value) {
                        SettingsIntSliderPreference(
                            title = stringResource(R.string.settings_status_lyric_secondary_opacity_value, desktopLyricStatusBarSecondaryOpacity),
                            summary = stringResource(R.string.settings_status_lyric_secondary_opacity_summary),
                            value = desktopLyricStatusBarSecondaryOpacity,
                            valueRange = 20..100,
                            valueText = "${desktopLyricStatusBarSecondaryOpacity.coerceIn(20, 100)}%",
                            onValueChange = { opacity ->
                                scope.launch {
                                    settingsManager.setDesktopLyricStatusBarSecondaryOpacity(opacity)
                                    applyDesktopLyricSettings()
                                }
                            }
                        )
                        } // search-anchor:end

                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_status_lyric_merge_secondary) {
                        SwitchPreference(
                            title = stringResource(R.string.settings_status_lyric_merge_secondary),
                            summary = stringResource(R.string.settings_status_lyric_merge_secondary_summary),
                            checked = desktopLyricStatusBarMergeSecondary,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    settingsManager.setDesktopLyricStatusBarMergeSecondary(enabled)
                                    applyDesktopLyricSettings()
                                }
                            }
                        )
                        } // search-anchor:end

                    }
                } else {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_floating_lyric_hide_when_paused) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_floating_lyric_hide_when_paused),
                        summary = stringResource(R.string.settings_floating_lyric_hide_when_paused_summary),
                        checked = desktopLyricHideWhenPaused,
                        onCheckedChange = { enabled ->
                            playerViewModel?.setDesktopLyricHideWhenPaused(enabled)
                                ?: scope.launch { settingsManager.setDesktopLyricHideWhenPaused(enabled) }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_hide_in_landscape) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_desktop_lyric_hide_in_landscape),
                        summary = stringResource(R.string.settings_desktop_lyric_hide_in_landscape_summary),
                        checked = desktopLyricHideInLandscape,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                settingsManager.setDesktopLyricHideInLandscape(enabled)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_width_value) {
                    SettingsIntSliderPreference(
                        title = stringResource(R.string.settings_desktop_lyric_width_value, desktopLyricWidth),
                        summary = stringResource(R.string.settings_desktop_lyric_width_summary),
                        value = desktopLyricWidth,
                        valueRange = DesktopLyricSettings.MIN_WIDTH_PERCENT..DesktopLyricSettings.MAX_WIDTH_PERCENT,
                        valueText = "${desktopLyricWidth.coerceIn(DesktopLyricSettings.MIN_WIDTH_PERCENT, DesktopLyricSettings.MAX_WIDTH_PERCENT)}%",
                        onValueChange = { width ->
                            scope.launch {
                                settingsManager.setDesktopLyricWidth(width)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_line_position) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_desktop_lyric_line_position),
                        summary = stringResource(R.string.settings_desktop_lyric_line_position_summary),
                        items = desktopLyricLinePositionEntries,
                        selectedIndex = desktopLyricCurrentLinePosition
                            .coerceIn(0, SettingsManager.DESKTOP_LYRIC_LINE_POSITION_MAIN),
                        onSelectedIndexChange = { index ->
                            scope.launch {
                                settingsManager.setDesktopLyricCurrentLinePosition(index)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_unsung_opacity_override) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_desktop_lyric_unsung_opacity_override),
                        summary = stringResource(R.string.settings_desktop_lyric_unsung_opacity_override_summary),
                        checked = desktopLyricUnsungOpacityTenths >= 0,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                settingsManager.setDesktopLyricUnsungOpacityTenths(
                                    if (enabled) sharedLyricUnsungOpacity.coerceIn(0, 100) * 10 else -1
                                )
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    if (desktopLyricUnsungOpacityTenths >= 0 /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_unsung_opacity)) {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_desktop_lyric_unsung_opacity) {
                        SettingsFloatSliderPreference(
                            title = stringResource(
                                R.string.settings_desktop_lyric_unsung_opacity,
                                desktopLyricUnsungOpacityTenths / 10f
                            ),
                            summary = stringResource(R.string.settings_desktop_lyric_unsung_opacity_summary),
                            value = desktopLyricUnsungOpacityTenths / 10f,
                            valueRange = 0f..100f,
                            valueText = "${desktopLyricUnsungOpacityTenths.coerceIn(0, 1000) / 10f}%",
                            decimalPlaces = 1,
                            onValueChange = { value ->
                                scope.launch {
                                    settingsManager.setDesktopLyricUnsungOpacityTenths(
                                        (value * 10f).toInt().coerceIn(0, 1000)
                                    )
                                    applyDesktopLyricSettings()
                                }
                            }
                        )
                        } // search-anchor:end
                    }

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_lock_desktop_lyric) {
                    SwitchPreference(
                        title = stringResource(R.string.settings_lock_desktop_lyric),
                        summary = stringResource(R.string.settings_lock_desktop_lyric_summary),
                        checked = desktopLyricLocked,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                settingsManager.setDesktopLyricLocked(enabled)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                    // search-anchor:start
                    SettingsSearchAnchor(R.string.desktop_lyric_reset_position) {
                    ArrowPreference(
                        title = stringResource(R.string.desktop_lyric_reset_position),
                        summary = stringResource(R.string.desktop_lyric_reset_position_summary),
                        onClick = {
                            scope.launch {
                                settingsManager.resetDesktopLyricPosition()
                                withContext(Dispatchers.Main) {
                                    context.startService(
                                        Intent(context, DesktopLyricService::class.java)
                                            .setAction(DesktopLyricService.ACTION_RESET_POSITION)
                                    )
                                    context.toast(R.string.desktop_lyric_reset_position_done)
                                }
                            }
                        }
                    )
                    } // search-anchor:end

                }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_hide_on_player_page) {
            SwitchPreference(
                title = stringResource(R.string.settings_desktop_lyric_hide_on_player_page),
                summary = stringResource(R.string.settings_desktop_lyric_hide_on_player_page_summary),
                checked = desktopLyricHideOnPlayerPage,
                onCheckedChange = { enabled ->
                    scope.launch {
                        settingsManager.setDesktopLyricHideOnPlayerPage(enabled)
                        applyDesktopLyricSettings()
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_hide_on_lyrics_page) {
            SwitchPreference(
                title = stringResource(R.string.settings_desktop_lyric_hide_on_lyrics_page),
                summary = stringResource(R.string.settings_desktop_lyric_hide_on_lyrics_page_summary),
                checked = desktopLyricHideOnLyricsPage,
                onCheckedChange = { enabled ->
                    scope.launch {
                        settingsManager.setDesktopLyricHideOnLyricsPage(enabled)
                        applyDesktopLyricSettings()
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_desktop_lyric_sync_cover_content_color) {
            SwitchPreference(
                title = stringResource(R.string.settings_desktop_lyric_sync_cover_content_color),
                summary = stringResource(R.string.settings_desktop_lyric_sync_cover_content_color_summary),
                checked = desktopLyricSyncCoverContentColor,
                onCheckedChange = { enabled ->
                    scope.launch {
                        settingsManager.setDesktopLyricSyncCoverContentColor(enabled)
                        applyDesktopLyricSettings()
                    }
                }
            )
            } // search-anchor:end


            SettingsIntSliderPreference(
                title = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_font_scale else R.string.settings_desktop_lyric_font_scale,
                    activeLyricFontScale
                ),
                summary = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_font_scale_summary else R.string.settings_desktop_lyric_font_scale_summary
                ),
                value = activeLyricFontScale,
                valueRange = 80..220,
                valueText = "${activeLyricFontScale.coerceIn(80, 220)}%",
                onValueChange = { scale ->
                    scope.launch {
                        if (desktopLyricStatusBarMode) {
                            settingsManager.setDesktopLyricStatusBarFontScale(scale)
                        } else {
                            settingsManager.setDesktopLyricFontScale(scale)
                        }
                        applyDesktopLyricSettings()
                    }
                }
            )

            SettingsIntSliderPreference(
                title = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_translation_scale else R.string.settings_desktop_lyric_translation_scale,
                    activeLyricTranslationScale
                ),
                summary = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_translation_scale_summary else R.string.settings_desktop_lyric_translation_scale_summary
                ),
                value = activeLyricTranslationScale,
                valueRange = 80..220,
                valueText = "${activeLyricTranslationScale.coerceIn(80, 220)}%",
                onValueChange = { scale ->
                    scope.launch {
                        if (desktopLyricStatusBarMode) {
                            settingsManager.setDesktopLyricStatusBarTranslationScale(scale)
                        } else {
                            settingsManager.setDesktopLyricTranslationScale(scale)
                        }
                        applyDesktopLyricSettings()
                    }
                }
            )

            SettingsIntSliderPreference(
                title = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_opacity else R.string.settings_desktop_lyric_opacity,
                    activeLyricOpacity
                ),
                summary = stringResource(
                    if (desktopLyricStatusBarMode) R.string.settings_status_lyric_opacity_summary else R.string.settings_desktop_lyric_opacity_summary
                ),
                value = activeLyricOpacity,
                valueRange = 35..100,
                valueText = "${activeLyricOpacity.coerceIn(35, 100)}%",
                onValueChange = { opacity ->
                    scope.launch {
                        if (desktopLyricStatusBarMode) {
                            settingsManager.setDesktopLyricStatusBarOpacity(opacity)
                        } else {
                            settingsManager.setDesktopLyricOpacity(opacity)
                        }
                        applyDesktopLyricSettings()
                    }
                }
            )

            if (!desktopLyricStatusBarMode /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_glow, R.string.settings_desktop_lyric_glow_radius, R.string.settings_desktop_lyric_outline, R.string.settings_desktop_lyric_outline_color, R.string.settings_desktop_lyric_background, R.string.settings_desktop_lyric_background_opacity)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_desktop_lyric_glow) {
                SwitchPreference(
                    title = stringResource(R.string.settings_desktop_lyric_glow),
                    summary = stringResource(R.string.settings_desktop_lyric_glow_summary),
                    checked = desktopLyricGlowEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setDesktopLyricGlowEnabled(enabled)
                            applyDesktopLyricSettings()
                        }
                    }
                )
                } // search-anchor:end

                if (desktopLyricGlowEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_glow_radius)) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_glow_radius) {
                    SettingsFloatSliderPreference(
                        title = stringResource(
                            R.string.settings_desktop_lyric_glow_radius,
                            desktopLyricGlowRadiusTenths / 10f
                        ),
                        summary = "",
                        value = desktopLyricGlowRadiusTenths / 10f,
                        valueRange = 0f..200f,
                        valueText = "${desktopLyricGlowRadiusTenths.coerceIn(0, 2000) / 10f}%",
                        decimalPlaces = 1,
                        onValueChange = { value ->
                            scope.launch {
                                settingsManager.setDesktopLyricGlowRadiusTenths(
                                    (value * 10f).toInt().coerceIn(0, 2000)
                                )
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end
                }

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_desktop_lyric_outline) {
                SwitchPreference(
                    title = stringResource(R.string.settings_desktop_lyric_outline),
                    summary = stringResource(R.string.settings_desktop_lyric_outline_summary),
                    checked = desktopLyricOutlineEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setDesktopLyricOutlineEnabled(enabled)
                            applyDesktopLyricSettings()
                        }
                    }
                )
                } // search-anchor:end

                if (desktopLyricOutlineEnabled || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_outline_color) /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_outline_color)) {
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_outline_color) {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.settings_desktop_lyric_outline_color) {
                        ArrowPreference(
                            title = stringResource(R.string.settings_desktop_lyric_outline_color),
                            summary = if (outlineColor == DesktopLyricSettings.AUTO_OUTLINE) {
                                stringResource(R.string.settings_desktop_lyric_outline_auto)
                            } else String.format("#%06X", 0xFFFFFF and outlineColor),
                            onClick = {
                                editingOutline = true
                                showColorPickerSheet = true
                            }
                        )
                        } // search-anchor:end
                    }
                }

                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_desktop_lyric_background) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_desktop_lyric_background),
                    summary = desktopLyricBackgroundLabels.getOrElse(desktopLyricBackgroundMode) {
                        desktopLyricBackgroundLabels.first()
                    },
                    items = desktopLyricBackgroundEntries,
                    selectedIndex = desktopLyricBackgroundMode,
                    onSelectedIndexChange = { mode ->
                        scope.launch {
                            settingsManager.setDesktopLyricBackgroundMode(mode)
                            applyDesktopLyricSettings()
                        }
                    }
                )
                } // search-anchor:end


                if (desktopLyricBackgroundMode != 0 /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_background_opacity)) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_desktop_lyric_background_opacity) {
                    SettingsIntSliderPreference(
                        title = stringResource(
                            R.string.settings_desktop_lyric_background_opacity,
                            desktopLyricBackgroundOpacity
                        ),
                        summary = stringResource(R.string.settings_desktop_lyric_background_opacity_summary),
                        value = desktopLyricBackgroundOpacity,
                        valueRange = 20..90,
                        valueText = "${desktopLyricBackgroundOpacity.coerceIn(20, 90)}%",
                        onValueChange = { opacity ->
                            scope.launch {
                                settingsManager.setDesktopLyricBackgroundOpacity(opacity)
                                applyDesktopLyricSettings()
                            }
                        }
                    )
                    } // search-anchor:end

                }
            }

            if (!desktopLyricSyncCoverContentColor /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_desktop_lyric_color, R.string.common_custom)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_desktop_lyric_color) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_desktop_lyric_color),
                    summary = stringResource(R.string.settings_desktop_lyric_color_summary),
                    items = desktopLyricColorEntries,
                    selectedIndex = selectedDesktopLyricColorIndex,
                    onSelectedIndexChange = { index ->
                        val color = desktopLyricColorPresets.getOrNull(index)?.second ?: android.graphics.Color.WHITE
                        scope.launch {
                            settingsManager.setDesktopLyricTextColor(color)
                            applyDesktopLyricSettings()
                        }
                    }
                )
                } // search-anchor:end

                // search-anchor:start
                SettingsSearchAnchor(R.string.common_custom) {
                ArrowPreference(
                    title = stringResource(R.string.common_custom),
                    summary = String.format("#%06X", 0xFFFFFF and activeLyricTextColor),
                    onClick = {
                        editingOutline = false
                        showColorPickerSheet = true
                    }
                )
                } // search-anchor:end

            }
    }

    EllaMiuixBottomSheet(
        show = showColorPickerSheet,
        title = stringResource(
            if (editingOutline) R.string.settings_desktop_lyric_outline_color else R.string.settings_desktop_lyric_color
        ),
        onDismissRequest = { showColorPickerSheet = false }
    ) {
        var pickerColor by remember(showColorPickerSheet, editingOutline) {
            mutableStateOf(
                if (editingOutline) desktopLyricOutlineColor(activeLyricTextColor, outlineColor).copy(alpha = 1f)
                else Color(activeLyricTextColor)
            )
        }
        fun saveColor(color: Int) {
            showColorPickerSheet = false
            scope.launch {
                if (editingOutline) settingsManager.setDesktopLyricOutlineColor(color)
                else settingsManager.setDesktopLyricTextColor(color)
                applyDesktopLyricSettings()
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            if (editingOutline) {
                CompositionLocalProvider(LocalLyricTextOutline provides pickerColor) {
                    LyricAuxiliaryText(
                        text = stringResource(R.string.lyric_match_preview) + "  " +
                            String.format("#%06X", pickerColor.toArgb() and 0xFFFFFF),
                        style = TextStyle(
                            color = Color(activeLyricTextColor), fontSize = 22.sp,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                        ),
                        modifier = Modifier.fillMaxWidth().background(Color.Gray).padding(vertical = 10.dp)
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            ColorPicker(
                color = pickerColor,
                onColorChanged = { pickerColor = if (editingOutline) it.copy(alpha = 1f) else it },
                colorSpace = ColorSpace.HSV,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (editingOutline) {
                    Button(
                        onClick = { saveColor(DesktopLyricSettings.AUTO_OUTLINE) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(text = stringResource(R.string.settings_desktop_lyric_outline_auto))
                    }
                }
                Button(onClick = { saveColor(pickerColor.toArgb()) }, modifier = Modifier.weight(1f)) {
                    Text(text = stringResource(R.string.common_confirm))
                }
            }
        }
    }
}
