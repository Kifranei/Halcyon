package com.ella.music.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ella.music.R
import com.ella.music.data.ExternalAudioToolConfig
import com.ella.music.data.ExternalAudioToolLaunchMode
import com.ella.music.data.SettingsManager
import com.ella.music.data.decodeExternalAudioToolCustomApps
import com.ella.music.data.model.Song

@Composable
internal fun SpectrumViewerChoiceSheet(
    show: Boolean,
    song: Song,
    onDismiss: () -> Unit,
    externalOnly: Boolean = false
) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsManager.getInstance(context) }
    val rawConfig by settings.spectrumViewerId.collectAsState(initial = SpectrumViewerLauncher.BUILTIN)
    val rawCustomApps by settings.externalAudioToolCustomApps.collectAsState(initial = "")
    val customApps = remember(rawCustomApps) { decodeExternalAudioToolCustomApps(rawCustomApps) }
    val availableIds = remember(customApps) { SpectrumViewerLauncher.viewerIds + customApps.map { it.id } }
    val toolConfig = remember(rawConfig, availableIds) {
        ExternalAudioToolConfig.parse(
            raw = rawConfig,
            defaultOrder = availableIds,
            defaultLaunchMode = ExternalAudioToolLaunchMode.NewTaskExcludeRecents
        )
    }
    val options = remember(toolConfig, availableIds, externalOnly) {
        val configured = toolConfig.visibleIds(availableIds).filter { it in availableIds }
        (configured.ifEmpty { availableIds })
            .filterNot { externalOnly && it == SpectrumViewerLauncher.BUILTIN }
    }
    EllaMiuixBottomSheet(
        show = show,
        enableNestedScroll = false,
        title = stringResource(if (externalOnly) R.string.spectrum_open_external else R.string.song_more_view_spectrum),
        onDismissRequest = onDismiss
    ) {
        EllaMiuixSheetColumn(verticalPadding = 8.dp, spacing = 0.dp, showHandle = false) {
            EllaMiuixActionMenuGroup {
                options.forEach { id ->
                    val custom = customApps.firstOrNull { it.id == id }
                    val label = custom?.label ?: when (id) {
                        SpectrumViewerLauncher.BUILTIN -> stringResource(R.string.settings_spectrum_builtin)
                        SpectrumViewerLauncher.ASPECT_PRO -> stringResource(R.string.settings_spectrum_aspect_pro)
                        SpectrumViewerLauncher.KASPEK -> stringResource(R.string.settings_spectrum_kaspek)
                        else -> stringResource(R.string.settings_spectrum_salt)
                    }
                    SongMenuItem(label, onClick = {
                        SpectrumViewerLauncher.open(context, song, id, toolConfig.launchMode, custom)
                        onDismiss()
                    })
                }
            }
        }
    }
}
