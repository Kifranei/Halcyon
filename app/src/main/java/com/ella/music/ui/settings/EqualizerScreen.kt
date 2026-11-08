package com.ella.music.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.player.AudioEffectSettings
import com.ella.music.player.AudioEffectState
import com.ella.music.ui.components.EllaSmallTopAppBar
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.VerticalSlider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerPreference
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import com.ella.music.ui.components.ellaLayerBackdrop
import kotlin.math.roundToInt

@Composable
fun EqualizerScreen(
    onBack: () -> Unit,
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val pageBackground = com.ella.music.ui.components.ellaPageBackground()

    val capabilities by AudioEffectState.capabilities.collectAsState()
    val eqEnabled by settingsManager.eqEnabled.collectAsStateSeeded(initial = false)
    val eqPreset by settingsManager.eqPreset.collectAsStateSeeded(initial = AudioEffectSettings.PRESET_CUSTOM)
    val bandLevels by settingsManager.eqBandLevelsMb.collectAsStateSeeded(initial = emptyList())
    val masterGainEnabled by settingsManager.masterGainEnabled.collectAsStateSeeded(initial = false)
    val masterGainTenthsDb by settingsManager.masterGainTenthsDb.collectAsStateSeeded(initial = 0)
    val eqQ by settingsManager.eqQ.collectAsStateSeeded(initial = AudioEffectSettings.EQ_Q_DEFAULT)
    val toneBassDb by settingsManager.toneBassDb.collectAsStateSeeded(initial = 0)
    val toneTrebleDb by settingsManager.toneTrebleDb.collectAsStateSeeded(initial = 0)
    val compressorEnabled by settingsManager.compressorEnabled.collectAsStateSeeded(initial = false)
    val compressorThresholdDb by settingsManager.compressorThresholdDb.collectAsStateSeeded(initial = -18)
    val compressorRatio by settingsManager.compressorRatio.collectAsStateSeeded(initial = 2)
    val compressorMakeupDb by settingsManager.compressorMakeupDb.collectAsStateSeeded(initial = 0)
    val stereoWidth by settingsManager.stereoWidth.collectAsStateSeeded(initial = 100)
    val surround360Enabled by settingsManager.surround360Enabled.collectAsStateSeeded(initial = false)
    val surround360Intensity by settingsManager.surround360Intensity.collectAsStateSeeded(initial = 50)
    val surround360RotationSpeed by settingsManager.surround360RotationSpeed.collectAsStateSeeded(initial = 30)
    val panoramic360Enabled by settingsManager.panoramic360Enabled.collectAsStateSeeded(initial = false)
    val panoramic360Intensity by settingsManager.panoramic360Intensity.collectAsStateSeeded(initial = 50)
    val panoramic360AzimuthDegrees by settingsManager.panoramic360AzimuthDegrees.collectAsStateSeeded(initial = 0)
    val panoramic360ElevationDegrees by settingsManager.panoramic360ElevationDegrees.collectAsStateSeeded(initial = 0)
    val loudnessBalanceEnabled by settingsManager.loudnessBalanceEnabled.collectAsStateSeeded(initial = false)
    val loudnessPercent by settingsManager.loudnessPercent.collectAsStateSeeded(initial = 35)
    val channelBalance by settingsManager.channelBalance.collectAsStateSeeded(initial = 0)
    val crossfeedEnabled by settingsManager.crossfeedEnabled.collectAsStateSeeded(initial = false)
    val crossfeedLowCutHz by settingsManager.crossfeedLowCutHz.collectAsStateSeeded(initial = 300)
    val crossfeedHighCutHz by settingsManager.crossfeedHighCutHz.collectAsStateSeeded(initial = 2_000)
    val crossfeedAttenuationTenthsDb by settingsManager.crossfeedAttenuationTenthsDb.collectAsStateSeeded(initial = 60)
    val monoBassEnabled by settingsManager.monoBassEnabled.collectAsStateSeeded(initial = false)
    val monoBassCrossoverHz by settingsManager.monoBassCrossoverHz.collectAsStateSeeded(initial = 120)
    val monoBassAmount by settingsManager.monoBassAmount.collectAsStateSeeded(initial = 100)
    val speakerOutputEnabled by settingsManager.speakerOutputEnabled.collectAsStateSeeded(initial = false)
    val speakerOutputMode by settingsManager.speakerOutputMode.collectAsStateSeeded(initial = AudioEffectSettings.SPEAKER_OUTPUT_MODE_ELASTICITY)
    val speakerOutputStrength by settingsManager.speakerOutputStrength.collectAsStateSeeded(initial = 82)
    val dynamicEqEnabled by settingsManager.dynamicEqEnabled.collectAsStateSeeded(initial = false)
    val dynamicEqIntensity by settingsManager.dynamicEqIntensity.collectAsStateSeeded(initial = 50)
    val deEsserAmount by settingsManager.deEsserAmount.collectAsStateSeeded(initial = 45)
    val deEsserFrequencyHz by settingsManager.deEsserFrequencyHz.collectAsStateSeeded(initial = 6_500)
    val moogLadderEnabled by settingsManager.moogLadderEnabled.collectAsStateSeeded(initial = false)
    val moogLadderMode by settingsManager.moogLadderMode.collectAsStateSeeded(initial = AudioEffectSettings.MOOG_LADDER_MODE_LOW_PASS_24)
    val moogLadderCutoffHz by settingsManager.moogLadderCutoffHz.collectAsStateSeeded(initial = 12_000)
    val moogLadderResonance by settingsManager.moogLadderResonance.collectAsStateSeeded(initial = 20)
    val moogLadderDriveDb by settingsManager.moogLadderDriveDb.collectAsStateSeeded(initial = 0)
    val moogLadderMix by settingsManager.moogLadderMix.collectAsStateSeeded(initial = 100)
    val peakLimiterEnabled by settingsManager.peakLimiterEnabled.collectAsStateSeeded(initial = true)
    val platformSpatialRequested by settingsManager.platformSpatialAudioEnabled.collectAsStateSeeded(initial = false)
    val platformSpatialSnapshot = remember(platformSpatialRequested, surround360Enabled, panoramic360Enabled) {
        com.ella.music.player.AndroidSpatialAudio.snapshot(context)
    }
    val reverbPreset by settingsManager.reverbPreset.collectAsStateSeeded(initial = AudioEffectSettings.REVERB_PRESET_OFF)

    val accent = MiuixTheme.colorScheme.primary

    val settingsBackdrop = rememberLayerBackdrop()
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBackground)
    ) {
        EllaSmallTopAppBar(
            backdrop = settingsBackdrop,
            modifier = Modifier.zIndex(1f),
            title = stringResource(R.string.equalizer_screen_title),
            color = pageBackground,
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = GlassChevronBackwardIcon,
                        contentDescription = stringResource(R.string.common_back),
                        tint = MiuixTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .ellaLayerBackdrop(settingsBackdrop)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp)
        ) {
            Spacer(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars))
            Spacer(modifier = Modifier.height(56.dp))
            Spacer(modifier = Modifier.height(8.dp))

            val caps = capabilities
            if (caps == null) {
                SettingsCardGroup(highlight = highlightKey == "equalizer_unavailable") {
                    Text(
                        text = stringResource(R.string.equalizer_unavailable),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(18.dp)
                    )
                }
                Spacer(modifier = Modifier.height(160.dp))
                return@Column
            }

            if (!caps.supported) {
                SettingsCardGroup(highlight = highlightKey == "equalizer_unavailable") {
                    Text(
                        text = stringResource(R.string.equalizer_unavailable),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(18.dp)
                    )
                }
                Spacer(modifier = Modifier.height(160.dp))
                return@Column
            } else {
                SmallTitle(text = stringResource(R.string.equalizer_section_eq))
                SettingsCardGroup(highlight = highlightKey == "equalizer") {
                    Column {
                        SettingsFocusAnchor(active = highlightKey == "equalizer") {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_master) {
                            SwitchPreference(
                                title = stringResource(R.string.equalizer_master),
                                summary = stringResource(R.string.equalizer_band_count, caps.displayBandCount),
                                checked = eqEnabled,
                                onCheckedChange = { scope.launch { settingsManager.setEqEnabled(it) } }
                            )
                            } // search-anchor:end

                        }

                        val presetNames = eqPresetDisplayNames()
                        val presetItems = buildList {
                            add(DropdownItem(title = stringResource(R.string.equalizer_preset_custom)))
                            presetNames.forEachIndexed { index, name ->
                                if (index in caps.presetBandLevelsMb.indices) add(DropdownItem(title = name))
                            }
                        }
                        val selectedPresetIndex = if (eqPreset in caps.presetBandLevelsMb.indices) eqPreset + 1 else 0
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_preset) {
                        EllaSpinnerPreference(
                            title = stringResource(R.string.equalizer_preset),
                            items = presetItems,
                            selectedIndex = selectedPresetIndex,
                            onSelectedIndexChange = { index ->
                                scope.launch {
                                    if (index <= 0) {
                                        settingsManager.setEqPreset(AudioEffectSettings.PRESET_CUSTOM)
                                    } else {
                                        val presetIndex = index - 1
                                        val levels = caps.presetBandLevelsMb.getOrNull(presetIndex)
                                            ?: List(caps.displayBandCount) { 0 }
                                        settingsManager.setEqPresetWithBands(presetIndex, levels.toDisplayBandLevels(caps))
                                    }
                                }
                            }
                        )
                        } // search-anchor:end

                    }
                }

                EqPresetSection(
                    settingsManager = settingsManager,
                    snapshot = EqPresetSnapshot(
                        bandLevelsMb = bandLevels,
                        eqQ = eqQ,
                        masterGainEnabled = masterGainEnabled,
                        masterGainTenthsDb = masterGainTenthsDb
                    ),
                    onApplyPreset = { preset ->
                        scope.launch {
                            settingsManager.setEqPresetWithBands(AudioEffectSettings.PRESET_CUSTOM, preset.bandLevelsMb)
                            settingsManager.setEqQ(preset.eqQ ?: AudioEffectSettings.EQ_Q_DEFAULT)
                            preset.masterGainTenthsDb?.let { gain ->
                                settingsManager.setMasterGainEnabled(true)
                                settingsManager.setMasterGainTenthsDb(gain)
                            }
                        }
                    }
                )

                SettingsCardGroup(highlight = highlightKey == "equalizer_bands") {
                    SettingsFocusAnchor(active = highlightKey == "equalizer_bands") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            for (band in 0 until caps.displayBandCount) {
                                val levelMb = bandLevels.getOrElse(band) { 0 }
                                val freqHz = caps.displayCenterFreqsHz.getOrElse(band) { 0 }
                                EqBandColumn(
                                    freqLabel = formatFreq(freqHz),
                                    gainLabel = formatGainDb(levelMb),
                                    levelMb = levelMb,
                                    minMb = caps.minLevelMb,
                                    maxMb = caps.maxLevelMb,
                                    onLevelChange = { newLevel ->
                                        val updated = MutableList(caps.displayBandCount) { idx -> bandLevels.getOrElse(idx) { 0 } }
                                        updated[band] = newLevel.coerceIn(caps.minLevelMb, caps.maxLevelMb)
                                        scope.launch { settingsManager.setEqBandLevelsMb(updated) }
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.equalizer_reset),
                    color = accent,
                    fontSize = 14.sp,
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(end = 8.dp, top = 2.dp, bottom = 6.dp)
                        .pointerInput(Unit) {
                            detectTapGestures {
                                scope.launch { settingsManager.setEqBandLevelsMb(List(caps.displayBandCount) { 0 }) }
                            }
                        }
                )

                SmallTitle(text = stringResource(R.string.equalizer_section_master_gain))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_master_gain) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_master_gain),
                            summary = stringResource(R.string.equalizer_master_gain_summary),
                            checked = masterGainEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setMasterGainEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (masterGainEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_master_gain)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_master_gain) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_master_gain),
                                valueText = String.format(Locale.ROOT, "%+.1f dB", masterGainTenthsDb / 10f),
                            value = masterGainTenthsDb,
                            inputScale = 10f,
                                range = AudioEffectSettings.MASTER_GAIN_MIN_TENTHS_DB..AudioEffectSettings.MASTER_GAIN_MAX_TENTHS_DB,
                                onChange = { scope.launch { settingsManager.setMasterGainTenthsDb(it) } }
                            )
                            } // search-anchor:end

                            Text(
                                text = stringResource(R.string.equalizer_master_gain_warning),
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setMasterGainEnabled(false)
                        settingsManager.setMasterGainTenthsDb(0)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_parametric))
                SettingsCardGroup {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.equalizer_eq_q) {
                    EqControlSlider(
                        title = stringResource(R.string.equalizer_eq_q),
                        valueText = String.format(Locale.ROOT, "%.2f", eqQ / 100f),
                        value = eqQ,
                        inputScale = 100f,
                        range = AudioEffectSettings.EQ_Q_MIN..AudioEffectSettings.EQ_Q_MAX,
                        onChange = { scope.launch { settingsManager.setEqQ(it) } }
                    )
                    } // search-anchor:end

                }
                SectionResetLink(accent) {
                    scope.launch { settingsManager.setEqQ(AudioEffectSettings.EQ_Q_DEFAULT) }
                }

                ParametricEqualizerSection(settingsManager)

                SmallTitle(text = stringResource(R.string.equalizer_section_tone))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_tone_bass) {
                        EqControlSlider(
                            title = stringResource(R.string.equalizer_tone_bass),
                            valueText = formatGainDbInt(toneBassDb),
                            value = toneBassDb,
                            range = AudioEffectSettings.TONE_GAIN_MIN_DB..AudioEffectSettings.TONE_GAIN_MAX_DB,
                            onChange = { scope.launch { settingsManager.setToneBassDb(it) } }
                        )
                        } // search-anchor:end

                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_tone_treble) {
                        EqControlSlider(
                            title = stringResource(R.string.equalizer_tone_treble),
                            valueText = formatGainDbInt(toneTrebleDb),
                            value = toneTrebleDb,
                            range = AudioEffectSettings.TONE_GAIN_MIN_DB..AudioEffectSettings.TONE_GAIN_MAX_DB,
                            onChange = { scope.launch { settingsManager.setToneTrebleDb(it) } }
                        )
                        } // search-anchor:end

                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setToneBassDb(0)
                        settingsManager.setToneTrebleDb(0)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_compressor))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_compressor_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_compressor_enable),
                            checked = compressorEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setCompressorEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (compressorEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_compressor_threshold, R.string.equalizer_compressor_ratio, R.string.equalizer_compressor_makeup)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_compressor_threshold) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_compressor_threshold),
                                valueText = "$compressorThresholdDb dB",
                                value = compressorThresholdDb,
                                range = AudioEffectSettings.COMP_THRESHOLD_MIN_DB..AudioEffectSettings.COMP_THRESHOLD_MAX_DB,
                                onChange = { scope.launch { settingsManager.setCompressorThresholdDb(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_compressor_ratio) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_compressor_ratio),
                                valueText = "$compressorRatio:1",
                                value = compressorRatio,
                                range = AudioEffectSettings.COMP_RATIO_MIN..AudioEffectSettings.COMP_RATIO_MAX,
                                onChange = { scope.launch { settingsManager.setCompressorRatio(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_compressor_makeup) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_compressor_makeup),
                                valueText = "+$compressorMakeupDb dB",
                                value = compressorMakeupDb,
                                range = AudioEffectSettings.COMP_MAKEUP_MIN_DB..AudioEffectSettings.COMP_MAKEUP_MAX_DB,
                                onChange = { scope.launch { settingsManager.setCompressorMakeupDb(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setCompressorEnabled(false)
                        settingsManager.setCompressorThresholdDb(-18)
                        settingsManager.setCompressorRatio(2)
                        settingsManager.setCompressorMakeupDb(0)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_dynamic_eq))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_dynamic_eq_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_dynamic_eq_enable),
                            summary = stringResource(R.string.equalizer_dynamic_eq_summary),
                            checked = dynamicEqEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setDynamicEqEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (dynamicEqEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_dynamic_eq_intensity, R.string.equalizer_deesser_amount, R.string.equalizer_deesser_frequency)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_dynamic_eq_intensity) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_dynamic_eq_intensity),
                                valueText = "$dynamicEqIntensity%",
                                value = dynamicEqIntensity,
                                range = AudioEffectSettings.DYNAMIC_EQ_PERCENT_MIN..AudioEffectSettings.DYNAMIC_EQ_PERCENT_MAX,
                                onChange = { scope.launch { settingsManager.setDynamicEqIntensity(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_deesser_amount) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_deesser_amount),
                                valueText = "$deEsserAmount%",
                                value = deEsserAmount,
                                range = AudioEffectSettings.DYNAMIC_EQ_PERCENT_MIN..AudioEffectSettings.DYNAMIC_EQ_PERCENT_MAX,
                                onChange = { scope.launch { settingsManager.setDeEsserAmount(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_deesser_frequency) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_deesser_frequency),
                                valueText = "$deEsserFrequencyHz Hz",
                                value = deEsserFrequencyHz,
                                range = AudioEffectSettings.DE_ESSER_FREQUENCY_MIN_HZ..AudioEffectSettings.DE_ESSER_FREQUENCY_MAX_HZ,
                                onChange = { scope.launch { settingsManager.setDeEsserFrequencyHz(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setDynamicEqEnabled(false)
                        settingsManager.setDynamicEqIntensity(50)
                        settingsManager.setDeEsserAmount(45)
                        settingsManager.setDeEsserFrequencyHz(6_500)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_moog_ladder))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_moog_ladder_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_moog_ladder_enable),
                            summary = stringResource(R.string.equalizer_moog_ladder_summary),
                            checked = moogLadderEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setMoogLadderEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (moogLadderEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_moog_ladder_mode, R.string.equalizer_moog_ladder_cutoff, R.string.equalizer_moog_ladder_resonance, R.string.equalizer_moog_ladder_drive, R.string.equalizer_moog_ladder_mix)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_moog_ladder_mode) {
                            EllaSpinnerPreference(
                                title = stringResource(R.string.equalizer_moog_ladder_mode),
                                items = moogLadderModeEntries(),
                                selectedIndex = moogLadderMode,
                                onSelectedIndexChange = { scope.launch { settingsManager.setMoogLadderMode(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_moog_ladder_cutoff) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_moog_ladder_cutoff),
                                valueText = "$moogLadderCutoffHz Hz",
                                value = moogLadderCutoffHz,
                                range = AudioEffectSettings.MOOG_LADDER_CUTOFF_MIN_HZ..AudioEffectSettings.MOOG_LADDER_CUTOFF_MAX_HZ,
                                onChange = { scope.launch { settingsManager.setMoogLadderCutoffHz(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_moog_ladder_resonance) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_moog_ladder_resonance),
                                valueText = "$moogLadderResonance%",
                                value = moogLadderResonance,
                                range = AudioEffectSettings.MOOG_LADDER_RESONANCE_MIN..AudioEffectSettings.MOOG_LADDER_RESONANCE_MAX,
                                onChange = { scope.launch { settingsManager.setMoogLadderResonance(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_moog_ladder_drive) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_moog_ladder_drive),
                                valueText = "$moogLadderDriveDb dB",
                                value = moogLadderDriveDb,
                                range = AudioEffectSettings.MOOG_LADDER_DRIVE_MIN_DB..AudioEffectSettings.MOOG_LADDER_DRIVE_MAX_DB,
                                onChange = { scope.launch { settingsManager.setMoogLadderDriveDb(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_moog_ladder_mix) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_moog_ladder_mix),
                                valueText = "$moogLadderMix%",
                                value = moogLadderMix,
                                range = AudioEffectSettings.MOOG_LADDER_MIX_MIN..AudioEffectSettings.MOOG_LADDER_MIX_MAX,
                                onChange = { scope.launch { settingsManager.setMoogLadderMix(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setMoogLadderEnabled(false)
                        settingsManager.setMoogLadderMode(AudioEffectSettings.MOOG_LADDER_MODE_LOW_PASS_24)
                        settingsManager.setMoogLadderCutoffHz(12_000)
                        settingsManager.setMoogLadderResonance(20)
                        settingsManager.setMoogLadderDriveDb(0)
                        settingsManager.setMoogLadderMix(100)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_peak_limiter))
                SettingsCardGroup {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.equalizer_peak_limiter_enable) {
                    SwitchPreference(
                        title = stringResource(R.string.equalizer_peak_limiter_enable),
                        summary = stringResource(R.string.equalizer_peak_limiter_summary),
                        checked = peakLimiterEnabled,
                        onCheckedChange = { scope.launch { settingsManager.setPeakLimiterEnabled(it) } }
                    )
                    } // search-anchor:end

                }

                SmallTitle(text = stringResource(R.string.equalizer_section_stereo))
                SettingsCardGroup {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.equalizer_stereo_width) {
                    EqControlSlider(
                        title = stringResource(R.string.equalizer_stereo_width),
                        valueText = "$stereoWidth%",
                        value = stereoWidth,
                        range = AudioEffectSettings.STEREO_WIDTH_MIN..AudioEffectSettings.STEREO_WIDTH_MAX,
                        onChange = { scope.launch { settingsManager.setStereoWidth(it) } }
                    )
                    } // search-anchor:end

                }
                SectionResetLink(accent) {
                    scope.launch { settingsManager.setStereoWidth(100) }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_surround_360))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_surround_360_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_surround_360_enable),
                            summary = stringResource(R.string.equalizer_surround_360_summary),
                            checked = surround360Enabled,
                            onCheckedChange = { scope.launch { settingsManager.setSurround360Enabled(it) } }
                        )
                        } // search-anchor:end

                        if (surround360Enabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_surround_360_intensity, R.string.equalizer_surround_360_rotation)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_surround_360_intensity) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_surround_360_intensity),
                                valueText = "$surround360Intensity%",
                                value = surround360Intensity,
                                range = AudioEffectSettings.SURROUND_360_INTENSITY_MIN..AudioEffectSettings.SURROUND_360_INTENSITY_MAX,
                                onChange = { scope.launch { settingsManager.setSurround360Intensity(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_surround_360_rotation) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_surround_360_rotation),
                                valueText = "$surround360RotationSpeed deg/s",
                                value = surround360RotationSpeed,
                                range = AudioEffectSettings.SURROUND_360_ROTATION_MIN..AudioEffectSettings.SURROUND_360_ROTATION_MAX,
                                onChange = { scope.launch { settingsManager.setSurround360RotationSpeed(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setSurround360Enabled(false)
                        settingsManager.setSurround360Intensity(50)
                        settingsManager.setSurround360RotationSpeed(30)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_panoramic_360))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_panoramic_360_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_panoramic_360_enable),
                            summary = stringResource(R.string.equalizer_panoramic_360_summary),
                            checked = panoramic360Enabled,
                            onCheckedChange = { scope.launch { settingsManager.setPanoramic360Enabled(it) } }
                        )
                        } // search-anchor:end

                        if (panoramic360Enabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_panoramic_360_intensity, R.string.equalizer_panoramic_360_azimuth, R.string.equalizer_panoramic_360_elevation)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_panoramic_360_intensity) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_panoramic_360_intensity),
                                valueText = "$panoramic360Intensity%",
                                value = panoramic360Intensity,
                                range = AudioEffectSettings.PANORAMIC_360_INTENSITY_MIN..AudioEffectSettings.PANORAMIC_360_INTENSITY_MAX,
                                onChange = { scope.launch { settingsManager.setPanoramic360Intensity(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_panoramic_360_azimuth) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_panoramic_360_azimuth),
                                valueText = "$panoramic360AzimuthDegrees deg",
                                value = panoramic360AzimuthDegrees,
                                range = AudioEffectSettings.PANORAMIC_360_AZIMUTH_MIN..AudioEffectSettings.PANORAMIC_360_AZIMUTH_MAX,
                                onChange = { scope.launch { settingsManager.setPanoramic360AzimuthDegrees(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_panoramic_360_elevation) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_panoramic_360_elevation),
                                valueText = "$panoramic360ElevationDegrees deg",
                                value = panoramic360ElevationDegrees,
                                range = AudioEffectSettings.PANORAMIC_360_ELEVATION_MIN..AudioEffectSettings.PANORAMIC_360_ELEVATION_MAX,
                                onChange = { scope.launch { settingsManager.setPanoramic360ElevationDegrees(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setPanoramic360Enabled(false)
                        settingsManager.setPanoramic360Intensity(50)
                        settingsManager.setPanoramic360AzimuthDegrees(0)
                        settingsManager.setPanoramic360ElevationDegrees(0)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_platform_spatial))
                SettingsCardGroup {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.equalizer_platform_spatial_enable) {
                    SwitchPreference(
                        title = stringResource(R.string.equalizer_platform_spatial_enable),
                        summary = when {
                            surround360Enabled || panoramic360Enabled -> stringResource(R.string.equalizer_platform_spatial_custom_active)
                            platformSpatialSnapshot.usable -> stringResource(R.string.equalizer_platform_spatial_available)
                            else -> stringResource(R.string.equalizer_platform_spatial_unavailable)
                        },
                        checked = platformSpatialRequested,
                        enabled = !surround360Enabled && !panoramic360Enabled && platformSpatialSnapshot.apiSupported,
                        onCheckedChange = { scope.launch { settingsManager.setPlatformSpatialAudioEnabled(it) } }
                    )
                    } // search-anchor:end

                }

                SmallTitle(text = stringResource(R.string.equalizer_section_loudness))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_loudness_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_loudness_enable),
                            summary = stringResource(R.string.equalizer_loudness_summary),
                            checked = loudnessBalanceEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setLoudnessBalanceEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (loudnessBalanceEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_loudness_amount, R.string.equalizer_channel_balance)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_loudness_amount) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_loudness_amount),
                                valueText = "$loudnessPercent%",
                                value = loudnessPercent,
                                range = AudioEffectSettings.LOUDNESS_PERCENT_MIN..AudioEffectSettings.LOUDNESS_PERCENT_MAX,
                                onChange = { scope.launch { settingsManager.setLoudnessPercent(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_channel_balance) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_channel_balance),
                                valueText = channelBalanceLabel(channelBalance),
                                value = channelBalance,
                                range = AudioEffectSettings.CHANNEL_BALANCE_MIN..AudioEffectSettings.CHANNEL_BALANCE_MAX,
                                onChange = { scope.launch { settingsManager.setChannelBalance(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setLoudnessBalanceEnabled(false)
                        settingsManager.setLoudnessPercent(35)
                        settingsManager.setChannelBalance(0)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_crossfeed))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_crossfeed_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_crossfeed_enable),
                            summary = stringResource(R.string.equalizer_crossfeed_summary),
                            checked = crossfeedEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setCrossfeedEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (crossfeedEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_crossfeed_low_cut, R.string.equalizer_crossfeed_high_cut, R.string.equalizer_crossfeed_attenuation)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_crossfeed_low_cut) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_crossfeed_low_cut),
                                valueText = "$crossfeedLowCutHz Hz",
                                value = crossfeedLowCutHz,
                                range = AudioEffectSettings.CROSSFEED_LOW_CUT_MIN_HZ..AudioEffectSettings.CROSSFEED_LOW_CUT_MAX_HZ,
                                onChange = { scope.launch { settingsManager.setCrossfeedLowCutHz(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_crossfeed_high_cut) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_crossfeed_high_cut),
                                valueText = "$crossfeedHighCutHz Hz",
                                value = crossfeedHighCutHz,
                                range = AudioEffectSettings.CROSSFEED_HIGH_CUT_MIN_HZ..AudioEffectSettings.CROSSFEED_HIGH_CUT_MAX_HZ,
                                onChange = { scope.launch { settingsManager.setCrossfeedHighCutHz(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_crossfeed_attenuation) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_crossfeed_attenuation),
                                valueText = String.format(Locale.ROOT, "%.1f dB", crossfeedAttenuationTenthsDb / 10f),
                            value = crossfeedAttenuationTenthsDb,
                            inputScale = 10f,
                                range = AudioEffectSettings.CROSSFEED_ATTENUATION_MIN_TENTHS_DB..AudioEffectSettings.CROSSFEED_ATTENUATION_MAX_TENTHS_DB,
                                onChange = { scope.launch { settingsManager.setCrossfeedAttenuationTenthsDb(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setCrossfeedEnabled(false)
                        settingsManager.setCrossfeedLowCutHz(300)
                        settingsManager.setCrossfeedHighCutHz(2_000)
                        settingsManager.setCrossfeedAttenuationTenthsDb(60)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_mono_bass))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_mono_bass_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_mono_bass_enable),
                            summary = stringResource(R.string.equalizer_mono_bass_summary),
                            checked = monoBassEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setMonoBassEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (monoBassEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_mono_bass_crossover, R.string.equalizer_mono_bass_amount)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_mono_bass_crossover) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_mono_bass_crossover),
                                valueText = "$monoBassCrossoverHz Hz",
                                value = monoBassCrossoverHz,
                                range = AudioEffectSettings.MONO_BASS_CROSSOVER_MIN_HZ..AudioEffectSettings.MONO_BASS_CROSSOVER_MAX_HZ,
                                onChange = { scope.launch { settingsManager.setMonoBassCrossoverHz(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_mono_bass_amount) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_mono_bass_amount),
                                valueText = "$monoBassAmount%",
                                value = monoBassAmount,
                                range = AudioEffectSettings.MONO_BASS_AMOUNT_MIN..AudioEffectSettings.MONO_BASS_AMOUNT_MAX,
                                onChange = { scope.launch { settingsManager.setMonoBassAmount(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setMonoBassEnabled(false)
                        settingsManager.setMonoBassCrossoverHz(120)
                        settingsManager.setMonoBassAmount(100)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_section_speaker))
                SettingsCardGroup {
                    Column {
                        // search-anchor:start
                        SettingsSearchAnchor(R.string.equalizer_speaker_enable) {
                        SwitchPreference(
                            title = stringResource(R.string.equalizer_speaker_enable),
                            summary = stringResource(R.string.equalizer_speaker_summary),
                            checked = speakerOutputEnabled,
                            onCheckedChange = { scope.launch { settingsManager.setSpeakerOutputEnabled(it) } }
                        )
                        } // search-anchor:end

                        if (speakerOutputEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.equalizer_speaker_mode, R.string.equalizer_speaker_strength)) {
                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_speaker_mode) {
                            EllaSpinnerPreference(
                                title = stringResource(R.string.equalizer_speaker_mode),
                                items = speakerOutputModeEntries(),
                                selectedIndex = speakerOutputMode,
                                onSelectedIndexChange = { scope.launch { settingsManager.setSpeakerOutputMode(it) } }
                            )
                            } // search-anchor:end

                            // search-anchor:start
                            SettingsSearchAnchor(R.string.equalizer_speaker_strength) {
                            EqControlSlider(
                                title = stringResource(R.string.equalizer_speaker_strength),
                                valueText = "$speakerOutputStrength%",
                                value = speakerOutputStrength,
                                range = AudioEffectSettings.SPEAKER_OUTPUT_STRENGTH_MIN..AudioEffectSettings.SPEAKER_OUTPUT_STRENGTH_MAX,
                                onChange = { scope.launch { settingsManager.setSpeakerOutputStrength(it) } }
                            )
                            } // search-anchor:end

                        }
                    }
                }
                SectionResetLink(accent) {
                    scope.launch {
                        settingsManager.setSpeakerOutputEnabled(false)
                        settingsManager.setSpeakerOutputMode(AudioEffectSettings.SPEAKER_OUTPUT_MODE_ELASTICITY)
                        settingsManager.setSpeakerOutputStrength(82)
                    }
                }

                SmallTitle(text = stringResource(R.string.equalizer_reverb))
                SettingsCardGroup {
                    val reverbEntries = reverbPresetEntries()
                    val selectedReverbIndex = reverbEntries
                        .indexOfFirst { it.first == reverbPreset }
                        .coerceAtLeast(0)
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.equalizer_reverb) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.equalizer_reverb),
                        items = reverbEntries.map { DropdownItem(title = it.second) },
                        selectedIndex = selectedReverbIndex,
                        onSelectedIndexChange = { index ->
                            reverbEntries.getOrNull(index)?.let { entry ->
                                scope.launch { settingsManager.setReverbPreset(entry.first) }
                            }
                        }
                    )
                    } // search-anchor:end

                }
            }

            Spacer(modifier = Modifier.height(160.dp))
        }
    }
}

@Composable
private fun EqBandColumn(
    freqLabel: String,
    gainLabel: String,
    levelMb: Int,
    minMb: Int,
    maxMb: Int,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var showInput by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = freqLabel,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        VerticalSlider(
            value = levelMb.toFloat().coerceIn(minMb.toFloat(), maxMb.toFloat()),
            onValueChange = { onLevelChange(it.roundToInt().coerceIn(minMb, maxMb)) },
            valueRange = minMb.toFloat()..maxMb.toFloat(),
            width = 18.dp,
            modifier = Modifier.height(180.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = gainLabel,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.clickable { showInput = true }
        )
    }
    SettingsNumberInputDialog(
        show = showInput, title = "$freqLabel (dB)", value = levelMb / 100f,
        valueRange = minMb / 100f..maxMb / 100f, decimalPlaces = 2,
        onDismissRequest = { showInput = false },
        onSave = { onLevelChange((it * 100f).roundToInt().coerceIn(minMb, maxMb)) }
    )
}

@Composable
internal fun EqControlSlider(
    title: String,
    valueText: String,
    value: Int,
    range: IntRange,
    inputScale: Float = 1f,
    onChange: (Int) -> Unit
) {
    var showInput by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { showInput = true },
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = title, fontSize = 14.sp, color = MiuixTheme.colorScheme.onSurface)
            Text(
                text = valueText,
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Slider(
            value = value.toFloat().coerceIn(range.first.toFloat(), range.last.toFloat()),
            onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat()
        )
    }
    SettingsNumberInputDialog(
        show = showInput, title = title, value = value / inputScale,
        valueRange = range.first / inputScale..range.last / inputScale,
        decimalPlaces = when (inputScale) { 10f -> 1; 100f -> 2; else -> 0 },
        onDismissRequest = { showInput = false },
        onSave = { onChange((it * inputScale).roundToInt().coerceIn(range)) }
    )
}

@Composable
private fun ColumnScope.SectionResetLink(accent: Color, onReset: () -> Unit) {
    Text(
        text = stringResource(R.string.equalizer_reset_section),
        color = accent,
        fontSize = 13.sp,
        modifier = Modifier
            .align(Alignment.End)
            .padding(end = 8.dp, top = 2.dp, bottom = 6.dp)
            .pointerInput(Unit) {
                detectTapGestures { onReset() }
            }
    )
}

/** Localized graphic-EQ preset names, aligned with FIXED_EQ_PRESET_BAND_LEVELS_MB order. */
@Composable
private fun eqPresetDisplayNames(): List<String> = listOf(
    stringResource(R.string.equalizer_preset_rock),
    stringResource(R.string.equalizer_preset_pop),
    stringResource(R.string.equalizer_preset_jazz),
    stringResource(R.string.equalizer_preset_classical),
    stringResource(R.string.equalizer_preset_dance),
    stringResource(R.string.equalizer_preset_electronic),
    stringResource(R.string.equalizer_preset_hiphop),
    stringResource(R.string.equalizer_preset_vocal),
    stringResource(R.string.equalizer_preset_acoustic),
    stringResource(R.string.equalizer_preset_bass_boost),
    stringResource(R.string.equalizer_preset_treble_boost)
)

/** Reverb presets in display order, paired with their AudioEffectSettings.REVERB_PRESET_* id. */
@Composable
private fun reverbPresetEntries(): List<Pair<Int, String>> = listOf(
    AudioEffectSettings.REVERB_PRESET_OFF to stringResource(R.string.equalizer_reverb_off),
    AudioEffectSettings.REVERB_PRESET_STUDIO to stringResource(R.string.equalizer_reverb_studio),
    AudioEffectSettings.REVERB_PRESET_SMALL_ROOM to stringResource(R.string.equalizer_reverb_small_room),
    AudioEffectSettings.REVERB_PRESET_MEDIUM_ROOM to stringResource(R.string.equalizer_reverb_medium_room),
    AudioEffectSettings.REVERB_PRESET_LARGE_ROOM to stringResource(R.string.equalizer_reverb_large_room),
    AudioEffectSettings.REVERB_PRESET_HALL to stringResource(R.string.equalizer_reverb_hall),
    AudioEffectSettings.REVERB_PRESET_CHURCH to stringResource(R.string.equalizer_reverb_church),
    AudioEffectSettings.REVERB_PRESET_PLATE to stringResource(R.string.equalizer_reverb_plate)
)

private fun formatGainDbInt(db: Int): String = if (db > 0) "+$db dB" else "$db dB"

@Composable
private fun channelBalanceLabel(balance: Int): String = when {
    balance < 0 -> stringResource(R.string.equalizer_channel_balance_left, -balance)
    balance > 0 -> stringResource(R.string.equalizer_channel_balance_right, balance)
    else -> stringResource(R.string.equalizer_channel_balance_center)
}

@Composable
private fun speakerOutputModeEntries(): List<DropdownItem> = listOf(
    DropdownItem(title = stringResource(R.string.equalizer_speaker_mode_elasticity)),
    DropdownItem(title = stringResource(R.string.equalizer_speaker_mode_powerful)),
    DropdownItem(title = stringResource(R.string.equalizer_speaker_mode_wide))
)

@Composable
private fun moogLadderModeEntries(): List<DropdownItem> = listOf(
    DropdownItem(title = stringResource(R.string.equalizer_moog_ladder_mode_low_pass_24)),
    DropdownItem(title = stringResource(R.string.equalizer_moog_ladder_mode_low_pass_12)),
    DropdownItem(title = stringResource(R.string.equalizer_moog_ladder_mode_high_pass_24)),
    DropdownItem(title = stringResource(R.string.equalizer_moog_ladder_mode_band_pass_12)),
    DropdownItem(title = stringResource(R.string.equalizer_moog_ladder_mode_notch))
)

private fun List<Int>.toDisplayBandLevels(caps: com.ella.music.player.EqualizerCapabilities): List<Int> {
    if (size == caps.displayBandCount) return this
    if (isEmpty()) return List(caps.displayBandCount) { 0 }
    return caps.displayCenterFreqsHz.map { displayFreq ->
        val sourceIndex = caps.centerFreqsHz.nearestBandIndex(displayFreq).takeIf { it >= 0 } ?: 0
        getOrElse(sourceIndex) { 0 }
    }
}

private fun List<Int>.nearestBandIndex(freqHz: Int): Int {
    if (isEmpty()) return -1
    var bestIndex = 0
    var bestDistance = Float.MAX_VALUE
    forEachIndexed { index, center ->
        val safeCenter = center.coerceAtLeast(1)
        val safeFreq = freqHz.coerceAtLeast(1)
        val distance = kotlin.math.abs(kotlin.math.ln(safeFreq.toFloat() / safeCenter.toFloat()))
        if (distance < bestDistance) {
            bestDistance = distance
            bestIndex = index
        }
    }
    return bestIndex
}

private fun formatFreq(hz: Int): String =
    if (hz >= 1000) "%.1fk".format(hz / 1000f) else hz.toString()

private fun formatGainDb(levelMb: Int): String {
    val db = levelMb / 100f
    return "%.1f".format(db)
}
