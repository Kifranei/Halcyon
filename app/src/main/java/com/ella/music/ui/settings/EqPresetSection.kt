package com.ella.music.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.EqCustomPreset
import com.ella.music.data.SettingsManager
import com.ella.music.data.SongAudioMode
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.ella.music.ui.components.ConfirmDangerDialog
import com.ella.music.ui.components.EllaIcons
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaMiuixDialogActions
import com.ella.music.ui.components.EllaSpinnerPreference
import com.ella.music.ui.components.ellaOverlayCardColors
import com.ella.music.ui.components.toast

/** The settings a saved preset consists of: the curve plus the two settings that shape it. */
internal data class EqPresetSnapshot(
    val bandLevelsMb: List<Int>,
    val eqQ: Int,
    val masterGainEnabled: Boolean,
    val masterGainTenthsDb: Int
) {
    /** Master gain is only stored when the user has it switched on. */
    val storedMasterGainTenthsDb: Int?
        get() = if (masterGainEnabled) masterGainTenthsDb else null
}

/**
 * "My presets" and the equalizer scope.
 *
 * @param snapshot the equalizer settings in use right now, saved when the user adds a preset
 * @param onApplyPreset receives a saved preset; the caller writes its curve into the active settings
 */
@Composable
internal fun EqPresetSection(
    settingsManager: SettingsManager,
    snapshot: EqPresetSnapshot,
    onApplyPreset: (EqCustomPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presets by settingsManager.eqCustomPresets.collectAsState(initial = emptyList())
    val songAudioMode by settingsManager.songAudioMode.collectAsState(initial = SongAudioMode.Shared)
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var showPresetList by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<EqCustomPreset?>(null) }
    var deleting by remember { mutableStateOf<EqCustomPreset?>(null) }
    val savedMessage = stringResource(R.string.equalizer_preset_saved)

    fun saveAs(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        scope.launch {
            // Saving under an existing preset's name replaces that preset's curve, so the list never
            // fills up with identically named entries.
            val existing = presets.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }
            if (existing != null) {
                settingsManager.updateEqCustomPreset(
                    existing.id, snapshot.bandLevelsMb, snapshot.eqQ, snapshot.storedMasterGainTenthsDb
                )
            } else {
                settingsManager.saveEqCustomPreset(
                    cleanName, snapshot.bandLevelsMb, snapshot.eqQ, snapshot.storedMasterGainTenthsDb
                )
            }
            context.toast(savedMessage.format(cleanName))
        }
    }

    SmallTitle(text = stringResource(R.string.equalizer_custom_presets_title))
    SettingsCardGroup {
        Column {
            Text(
                text = stringResource(R.string.equalizer_save_preset),
                fontSize = 14.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showSaveDialog = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            )
            if (presets.isNotEmpty()) {
                presets.forEach { preset ->
                    PresetRow(
                        preset = preset,
                        onApply = { onApplyPreset(preset) },
                        onOverwrite = {
                            scope.launch {
                                settingsManager.updateEqCustomPreset(
                                    preset.id, snapshot.bandLevelsMb, snapshot.eqQ, snapshot.storedMasterGainTenthsDb
                                )
                            }
                        },
                        onRename = { renaming = preset },
                        onDelete = { deleting = preset }
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.equalizer_custom_presets_empty),
                    fontSize = 13.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                )
            }
        }
    }

    SmallTitle(text = stringResource(R.string.equalizer_scope_title))
    SettingsCardGroup {
        Column {
            EllaSpinnerPreference(
                title = stringResource(R.string.equalizer_scope_title),
                items = listOf(
                    DropdownItem(title = stringResource(R.string.equalizer_scope_shared)),
                    DropdownItem(title = stringResource(R.string.equalizer_scope_per_song))
                ),
                selectedIndex = if (songAudioMode == SongAudioMode.PerSong) 1 else 0,
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setSongAudioMode(if (index == 1) SongAudioMode.PerSong else SongAudioMode.Shared)
                    }
                }
            )
            Text(
                text = stringResource(
                    if (songAudioMode == SongAudioMode.PerSong) R.string.equalizer_scope_per_song_summary
                    else R.string.equalizer_scope_shared_summary
                ),
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)
            )
        }
    }

    if (showSaveDialog) {
        EqPresetNameDialog(
            title = stringResource(R.string.equalizer_save_preset),
            confirmText = stringResource(R.string.common_save),
            initial = "",
            onDismiss = { showSaveDialog = false },
            onConfirm = { name ->
                showSaveDialog = false
                saveAs(name)
            }
        )
    }

    renaming?.let { preset ->
        EqPresetNameDialog(
            title = stringResource(R.string.equalizer_preset_rename),
            confirmText = stringResource(R.string.common_save),
            initial = preset.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                scope.launch { settingsManager.renameEqCustomPreset(preset.id, name) }
            }
        )
    }

    deleting?.let { preset ->
        ConfirmDangerDialog(
            show = true,
            title = stringResource(R.string.equalizer_preset_delete_title),
            message = stringResource(R.string.equalizer_preset_delete_message, preset.name),
            onDismiss = { deleting = null },
            onConfirm = {
                scope.launch { settingsManager.deleteEqCustomPreset(preset.id) }
                deleting = null
            }
        )
    }
}

/** One saved preset: tap the name to apply it, with overwrite, rename and delete alongside. */
@Composable
private fun PresetRow(
    preset: EqCustomPreset,
    onApply: () -> Unit,
    onOverwrite: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onApply)
            .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = preset.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.equalizer_preset_apply),
                fontSize = 12.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
            )
        }
        IconButton(onClick = onOverwrite) {
            Icon(
                imageVector = EllaIcons.Refresh,
                contentDescription = stringResource(R.string.equalizer_preset_overwrite),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onRename) {
            Icon(
                imageVector = EllaIcons.Edit,
                contentDescription = stringResource(R.string.equalizer_preset_rename),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                modifier = Modifier.size(20.dp)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = EllaIcons.Delete,
                contentDescription = stringResource(R.string.common_delete),
                tint = MiuixTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun EqPresetNameDialog(
    title: String,
    confirmText: String,
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial) }
    EllaMiuixDialog(
        show = true,
        title = title,
        onDismissRequest = onDismiss
    ) {
        Column(modifier = Modifier.padding(bottom = 18.dp)) {
            TextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.equalizer_preset_name_hint),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = confirmText,
                confirmEnabled = name.isNotBlank(),
                onCancel = onDismiss,
                onConfirm = { onConfirm(name) }
            )
        }
    }
}
