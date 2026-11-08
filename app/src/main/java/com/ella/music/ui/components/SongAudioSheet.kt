package com.ella.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.SongAudioMode
import com.ella.music.data.SongAudioProfile
import com.ella.music.data.model.Song
import com.ella.music.data.songAudioProfileKey
import com.ella.music.player.AudioEffectSettings
import com.ella.music.player.FIXED_EQ_BAND_COUNT
import com.ella.music.ui.settings.SettingsCardGroup
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.VerticalSlider
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

/** Centre frequencies of the fixed ten-band equalizer, in the equalizer page's order. */
private val SONG_AUDIO_EQ_FREQS_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
private const val SONG_AUDIO_EQ_MIN_MB = -1500
private const val SONG_AUDIO_EQ_MAX_MB = 1500
private const val SONG_AUDIO_VOLUME_DEFAULT = 100

/**
 * "This song's audio" (本歌曲音效): a per-song equalizer, master gain and volume, opened from the
 * song's action menu. This is the sheet content; the host wraps it in an [EllaMiuixBottomSheet].
 *
 * Every change is written straight to [SettingsManager.setSongAudioProfile] so the effect is heard
 * while the song plays: switches and buttons save at once, slider drags are debounced.
 */
@Composable
internal fun SongAudioSheet(
    song: Song,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember(context) { SettingsManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val profileKey = remember(song.path, song.fileSize, song.dateModified) {
        songAudioProfileKey(song.path, song.fileSize, song.dateModified)
    }
    val songAudioMode by settingsManager.songAudioMode.collectAsState(initial = SongAudioMode.Shared)
    val globalEqEnabled by settingsManager.eqEnabled.collectAsState(initial = false)
    val globalBands by settingsManager.eqBandLevelsMb.collectAsState(initial = emptyList())
    val globalGainEnabled by settingsManager.masterGainEnabled.collectAsState(initial = false)
    val globalGainTenths by settingsManager.masterGainTenthsDb.collectAsState(initial = 0)
    // The stored profile: the single source of truth for whether separate settings are on.
    val profiles by settingsManager.songAudioProfiles.collectAsState(initial = emptyMap())
    val storedProfile = profiles[profileKey]

    // The values under the sliders. Seeded from the stored profile, or from the shared settings
    // when the song has none yet, so turning the switch on starts from what is heard now.
    var bands by remember(profileKey) {
        mutableStateOf(normalizeBands(storedProfile?.bandLevelsMb ?: globalBands))
    }
    var eqEnabled by remember(profileKey) {
        mutableStateOf(storedProfile?.eqEnabled ?: globalEqEnabled)
    }
    var masterGainTenthsDb by remember(profileKey) {
        mutableStateOf(storedProfile?.masterGainTenthsDb ?: if (globalGainEnabled) globalGainTenths else 0)
    }
    var masterGainOn by remember(profileKey) {
        mutableStateOf(storedProfile?.masterGainTenthsDb != null || (storedProfile == null && globalGainEnabled))
    }
    var volumePercent by remember(profileKey) {
        mutableStateOf(storedProfile?.volumePercent ?: SONG_AUDIO_VOLUME_DEFAULT)
    }

    fun currentProfile(): SongAudioProfile = SongAudioProfile(
        bandLevelsMb = bands,
        eqEnabled = eqEnabled,
        masterGainTenthsDb = if (masterGainOn) masterGainTenthsDb else null,
        volumePercent = volumePercent
    )

    fun persist(profile: SongAudioProfile?) {
        // Null removes the song's entry; the data layer treats an empty profile the same way.
        scope.launch { settingsManager.setSongAudioProfile(profileKey, profile ?: SongAudioProfile()) }
    }

    // Slider drags land here and are written once the pointer pauses, instead of one DataStore
    // edit per frame. Switch taps write immediately and clear anything still waiting.
    val pending = remember { MutableStateFlow<SongAudioProfile?>(null) }
    @OptIn(FlowPreview::class)
    LaunchedEffect(profileKey) {
        pending.debounce(120).distinctUntilChanged().collect { profile ->
            if (profile != null) persist(profile)
        }
    }

    fun stageSliderChange() {
        pending.value = currentProfile()
    }

    fun saveNow() {
        pending.value = null
        persist(currentProfile())
    }

    /** The shared settings as they are right now, which is what a song starts from. */
    fun sharedProfile(): SongAudioProfile = SongAudioProfile(
        bandLevelsMb = normalizeBands(globalBands),
        eqEnabled = globalEqEnabled,
        masterGainTenthsDb = if (globalGainEnabled) globalGainTenths else null,
        volumePercent = SONG_AUDIO_VOLUME_DEFAULT
    )

    fun loadFrom(profile: SongAudioProfile) {
        bands = normalizeBands(profile.bandLevelsMb ?: globalBands)
        eqEnabled = profile.eqEnabled ?: globalEqEnabled
        masterGainTenthsDb = profile.masterGainTenthsDb ?: globalGainTenths
        masterGainOn = profile.masterGainTenthsDb != null
        volumePercent = profile.volumePercent ?: SONG_AUDIO_VOLUME_DEFAULT
    }

    val separate = storedProfile != null

    EllaMiuixSheetColumn(
        verticalPadding = 8.dp,
        spacing = 12.dp,
        showHandle = false
    ) {
        // Song header.
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.defaultColors(color = ellaOverlayCardColor())
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Text(
                    text = song.title.ifBlank { song.fileName },
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = song.artist.ifBlank { stringResource(R.string.player_unknown_artist) },
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Per-song audio is switched off globally: say so, and offer to switch it on.
        if (songAudioMode == SongAudioMode.Shared) {
            SettingsCardGroup {
                Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
                    Text(
                        text = stringResource(R.string.song_audio_mode_shared_notice),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        text = stringResource(R.string.song_audio_mode_enable),
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(top = 8.dp)
                            .clickable { scope.launch { settingsManager.setSongAudioMode(SongAudioMode.PerSong) } }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // "Use separate settings for this song".
        SettingsCardGroup {
            SwitchPreference(
                title = stringResource(R.string.song_audio_separate_switch),
                summary = stringResource(R.string.song_audio_separate_summary),
                checked = separate,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        val seeded = sharedProfile()
                        loadFrom(seeded)
                        pending.value = null
                        persist(seeded)
                    } else {
                        pending.value = null
                        persist(null)
                    }
                }
            )
        }

        if (separate) {
            // Equalizer for this song.
            SettingsCardGroup {
                Column {
                    SwitchPreference(
                        title = stringResource(R.string.equalizer_master),
                        summary = stringResource(R.string.song_audio_eq_summary),
                        checked = eqEnabled,
                        onCheckedChange = {
                            eqEnabled = it
                            saveNow()
                        }
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        for (band in 0 until FIXED_EQ_BAND_COUNT) {
                            val levelMb = bands.getOrElse(band) { 0 }
                            SongAudioBandColumn(
                                freqLabel = formatSongAudioFreq(SONG_AUDIO_EQ_FREQS_HZ[band]),
                                gainLabel = formatSongAudioGain(levelMb),
                                levelMb = levelMb,
                                onLevelChange = { newLevel ->
                                    val updated = bands.toMutableList()
                                    updated[band] = newLevel.coerceIn(SONG_AUDIO_EQ_MIN_MB, SONG_AUDIO_EQ_MAX_MB)
                                    bands = updated
                                    stageSliderChange()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.equalizer_reset),
                color = MiuixTheme.colorScheme.primary,
                fontSize = 14.sp,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(end = 8.dp, top = 2.dp, bottom = 6.dp)
                    .clickable {
                        bands = List(FIXED_EQ_BAND_COUNT) { 0 }
                        saveNow()
                    }
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            )

            // Master gain for this song.
            SettingsCardGroup {
                Column {
                    SwitchPreference(
                        title = stringResource(R.string.equalizer_master_gain),
                        summary = stringResource(R.string.song_audio_gain_summary),
                        checked = masterGainOn,
                        onCheckedChange = {
                            masterGainOn = it
                            saveNow()
                        }
                    )
                    if (masterGainOn) {
                        SongAudioControlSlider(
                            title = stringResource(R.string.equalizer_master_gain),
                            valueText = String.format(Locale.ROOT, "%+.1f dB", masterGainTenthsDb / 10f),
                            value = masterGainTenthsDb,
                            range = AudioEffectSettings.MASTER_GAIN_MIN_TENTHS_DB..AudioEffectSettings.MASTER_GAIN_MAX_TENTHS_DB,
                            onChange = { value ->
                                masterGainTenthsDb = value
                                stageSliderChange()
                            }
                        )
                    }
                }
            }

            // Per-song volume.
            SettingsCardGroup {
                Column {
                    SongAudioControlSlider(
                        title = stringResource(R.string.song_audio_volume),
                        valueText = "$volumePercent%",
                        value = volumePercent,
                        range = 0..SongAudioProfile.MAX_VOLUME_PERCENT,
                        onChange = { value ->
                            volumePercent = value
                            stageSliderChange()
                        }
                    )
                    Text(
                        text = stringResource(R.string.song_audio_volume_summary),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)
                    )
                }
            }

            // Apply the shared settings to this song / reset.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    text = stringResource(R.string.song_audio_apply_shared),
                    onClick = {
                        val shared = sharedProfile()
                        loadFrom(shared)
                        saveNow()
                    }
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                TextButton(
                    text = stringResource(R.string.song_audio_reset),
                    onClick = {
                        pending.value = null
                        persist(null)
                    }
                )
            }
        }
    }
}

/** One vertical equalizer band, built like the equalizer page's band columns. */
@Composable
private fun SongAudioBandColumn(
    freqLabel: String,
    gainLabel: String,
    levelMb: Int,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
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
            value = levelMb.toFloat().coerceIn(SONG_AUDIO_EQ_MIN_MB.toFloat(), SONG_AUDIO_EQ_MAX_MB.toFloat()),
            onValueChange = { onLevelChange(it.roundToInt().coerceIn(SONG_AUDIO_EQ_MIN_MB, SONG_AUDIO_EQ_MAX_MB)) },
            valueRange = SONG_AUDIO_EQ_MIN_MB.toFloat()..SONG_AUDIO_EQ_MAX_MB.toFloat(),
            width = 18.dp,
            modifier = Modifier.height(180.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = gainLabel,
            fontSize = 11.sp,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
    }
}

/** A titled horizontal slider; the title row shows the current value on the right. */
@Composable
private fun SongAudioControlSlider(
    title: String,
    valueText: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
}

private fun normalizeBands(bands: List<Int>?): List<Int> =
    List(FIXED_EQ_BAND_COUNT) { index -> bands?.getOrElse(index) { 0 } ?: 0 }

private fun formatSongAudioFreq(hz: Int): String =
    if (hz >= 1000) "%.1fk".format(Locale.ROOT, hz / 1000f) else hz.toString()

private fun formatSongAudioGain(levelMb: Int): String =
    "%.1f".format(Locale.ROOT, levelMb / 100f)
