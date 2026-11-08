package com.ella.music.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.dsp.PeqBand
import com.ella.music.dsp.PeqBandJsonCodec
import com.ella.music.dsp.PeqFilterType
import com.ella.music.dsp.PeqPresets
import com.ella.music.ui.components.EllaSpinnerPreference
import com.ella.music.ui.components.XiaomiCircleCheckbox
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale

/**
 * Parametric equalizer settings: 10 to 40 bands of any filter type, stored in RawS-Music's format.
 *
 * Bands are edited in memory and written back as one JSON string, so the audio processor decodes
 * them once per change rather than once per buffer.
 */
@Composable
internal fun ParametricEqualizerSection(settingsManager: SettingsManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val enabled by settingsManager.peqEnabled.collectAsState(initial = false)
    val storedBands by settingsManager.peqBands.collectAsState(initial = "")
    val preampTenths by settingsManager.peqPreampTenthsDb.collectAsState(initial = 0)

    // The stored JSON is the source of truth; every new stored value replaces the editing copy.
    var bands by remember { mutableStateOf(PeqBand.createDefaultBands()) }
    LaunchedEffect(storedBands) {
        bands = storedBands.takeIf { it.isNotBlank() }
            ?.let { json -> runCatching { PeqBandJsonCodec.decode(json) }.getOrNull() }
            ?: PeqBand.createDefaultBands()
    }

    fun persist(next: List<PeqBand>) {
        bands = next
        scope.launch { settingsManager.setPeqBands(PeqBandJsonCodec.encode(next)) }
    }

    SmallTitle(text = stringResource(R.string.equalizer_peq_section))
    SettingsCardGroup {
        Column {
            SwitchPreference(
                title = stringResource(R.string.equalizer_peq_enable),
                summary = stringResource(R.string.equalizer_peq_summary),
                checked = enabled,
                onCheckedChange = { scope.launch { settingsManager.setPeqEnabled(it) } }
            )
            if (!enabled) return@Column

            EqControlSlider(
                title = stringResource(R.string.equalizer_peq_preamp),
                valueText = String.format(Locale.ROOT, "%+.1f dB", preampTenths / 10f),
                value = preampTenths,
                inputScale = 10f,
                range = -1200..1200,
                onChange = { scope.launch { settingsManager.setPeqPreampTenthsDb(it) } }
            )

            Text(
                text = stringResource(R.string.equalizer_peq_import),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val text = context.clipboardText()
                        val imported = text?.let { runCatching { PeqPresets.importJson(it) }.getOrNull() }
                        if (imported == null) {
                            Toast.makeText(context, R.string.equalizer_peq_import_invalid, Toast.LENGTH_SHORT).show()
                        } else {
                            persist(imported.first)
                            Toast.makeText(
                                context,
                                context.getString(R.string.equalizer_peq_import_done, imported.first.size),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
            Text(
                text = stringResource(R.string.equalizer_peq_import_hint),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp)
            )

            bands.forEachIndexed { index, band ->
                PeqBandRow(
                    index = index,
                    band = band,
                    onChange = { updated -> persist(bands.toMutableList().apply { set(index, updated) }) }
                )
            }

            val limitText = stringResource(R.string.equalizer_peq_band_limit, PeqBand.MAX_FILTERS)
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(
                    text = stringResource(R.string.equalizer_peq_add_band),
                    fontSize = 14.sp,
                    color = if (bands.size < PeqBand.MAX_FILTERS) {
                        MiuixTheme.colorScheme.primary
                    } else {
                        MiuixTheme.colorScheme.disabledOnSecondaryVariant
                    },
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = bands.size < PeqBand.MAX_FILTERS) {
                            persist(bands + PeqBand(frequency = PeqPresets.fitBands(bands, bands.size + 1).last().frequency))
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                )
                Text(
                    text = stringResource(R.string.equalizer_peq_reset_bands),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.primary,
                    modifier = Modifier
                        .clickable { persist(PeqBand.createDefaultBands()) }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                )
            }
            Text(
                text = limitText,
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)
            )
        }
    }
}

/** One band: enabled checkbox, filter type, and tappable frequency / gain / Q values. */
@Composable
private fun PeqBandRow(
    index: Int,
    band: PeqBand,
    onChange: (PeqBand) -> Unit
) {
    val types = PeqFilterType.entries
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        XiaomiCircleCheckbox(checked = band.enabled, onCheckedChange = { onChange(band.copy(enabled = it)) })
        Text(
            text = stringResource(R.string.equalizer_peq_band, index + 1),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 50.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EllaSpinnerPreference(
            title = "",
            showValue = true,
            items = types.map { DropdownItem(title = PeqFilterType.displayName(it)) },
            selectedIndex = types.indexOf(band.type).coerceAtLeast(0),
            onSelectedIndexChange = { onChange(band.copy(type = types[it])) },
            modifier = Modifier.weight(1.1f)
        )
        PeqValueCell(
            label = stringResource(R.string.equalizer_peq_frequency),
            value = band.frequency,
            decimals = 0,
            range = 20f..20_000f,
            modifier = Modifier.weight(1f),
            onCommit = { onChange(band.copy(frequency = it)) }
        )
        PeqValueCell(
            label = "dB",
            value = band.gainDb,
            decimals = 1,
            range = PeqBand.UI_GAIN_RANGE,
            modifier = Modifier.weight(0.8f),
            onCommit = { onChange(band.copy(gainDb = it)) }
        )
        PeqValueCell(
            label = stringResource(R.string.equalizer_peq_q),
            value = band.q,
            decimals = 2,
            range = PeqBand.UI_Q_RANGE,
            modifier = Modifier.weight(0.8f),
            onCommit = { onChange(band.copy(q = it)) }
        )
    }
}

/** A tappable number: tapping opens the shared numeric input dialog. */
@Composable
private fun PeqValueCell(
    label: String,
    value: Float,
    decimals: Int,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    onCommit: (Float) -> Unit
) {
    var showInput by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.clickable { showInput = true }.padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "%.${decimals}f".format(Locale.ROOT, value),
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurface
        )
        Text(text = label, fontSize = 11.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
    SettingsNumberInputDialog(
        show = showInput,
        title = label,
        value = value,
        valueRange = range,
        decimalPlaces = decimals,
        onDismissRequest = { showInput = false },
        onSave = {
            showInput = false
            onCommit(it.coerceIn(range.start, range.endInclusive))
        }
    )
}

private fun Context.clipboardText(): String? = runCatching {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
}.getOrNull()
