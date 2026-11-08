package com.ella.music.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import com.ella.music.data.ExternalAudioToolConfig
import com.ella.music.data.ExternalAudioToolCustomApp
import com.ella.music.data.ExternalAudioToolLaunchMode
import com.ella.music.data.SettingsManager
import com.ella.music.data.decodeExternalAudioToolCustomApps
import com.ella.music.data.encodeExternalAudioToolCustomApps
import com.ella.music.data.stableExternalAudioToolCustomId
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ExternalAudioToolSettingsCategory {
    Metadata,
    LyricTiming,
    Spectrum
}

/** Category-specific defaults: the option order and the launch mode used when nothing is stored. */
private fun defaultToolOrder(
    category: ExternalAudioToolSettingsCategory,
    customApps: List<ExternalAudioToolCustomApp>
): List<String> = when (category) {
    ExternalAudioToolSettingsCategory.Metadata -> ExternalAudioToolCatalog.metadataDefaultOrder(customApps)
    ExternalAudioToolSettingsCategory.LyricTiming -> ExternalAudioToolCatalog.lyricTimingDefaultOrder(customApps)
    ExternalAudioToolSettingsCategory.Spectrum -> SpectrumViewerLauncher.viewerIds + customApps.map { it.id }
}

private fun defaultToolLaunchMode(category: ExternalAudioToolSettingsCategory): ExternalAudioToolLaunchMode =
    if (category == ExternalAudioToolSettingsCategory.Spectrum) {
        ExternalAudioToolLaunchMode.NewTaskExcludeRecents
    } else {
        ExternalAudioToolLaunchMode.CurrentTask
    }

private suspend fun SettingsManager.persistToolConfig(
    category: ExternalAudioToolSettingsCategory,
    config: ExternalAudioToolConfig
) {
    val serialized = config.serialize()
    when (category) {
        ExternalAudioToolSettingsCategory.Metadata -> setMetadataEditorId(serialized)
        ExternalAudioToolSettingsCategory.LyricTiming -> setLyricTimingEditorId(serialized)
        ExternalAudioToolSettingsCategory.Spectrum -> setSpectrumViewerId(serialized)
    }
}

/**
 * Reorderable multi-select configuration shared by settings and player quick-action long presses.
 *
 * The sheet is a draft editor: checkbox changes and the launch mode reach storage only when Save is
 * tapped. The draft follows the stored config while it has no local edits, so edits made elsewhere
 * (for example a custom app added from the manager) are picked up instead of being overwritten.
 */
@Composable
fun ExternalAudioToolSettingsSheet(
    category: ExternalAudioToolSettingsCategory,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember(context) { SettingsManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val rawCustomApps by settings.externalAudioToolCustomApps.collectAsState(initial = "")
    val customApps = remember(rawCustomApps) { decodeExternalAudioToolCustomApps(rawCustomApps) }
    val rawConfig by when (category) {
        ExternalAudioToolSettingsCategory.Metadata -> settings.metadataEditorId
        ExternalAudioToolSettingsCategory.LyricTiming -> settings.lyricTimingEditorId
        ExternalAudioToolSettingsCategory.Spectrum -> settings.spectrumViewerId
    }.collectAsState(initial = "")

    val defaultOrder = remember(category, customApps) { defaultToolOrder(category, customApps) }
    val defaultLaunchMode = defaultToolLaunchMode(category)
    val config = remember(rawConfig, defaultOrder, defaultLaunchMode) {
        ExternalAudioToolConfig.parse(rawConfig, defaultOrder, defaultLaunchMode)
    }

    var draftItems by remember { mutableStateOf<List<ReorderableSelectionItem>?>(null) }
    var draftLaunchMode by remember { mutableStateOf<ExternalAudioToolLaunchMode?>(null) }
    val launchMode = draftLaunchMode ?: config.launchMode

    val builtinMetadataLabel = stringResource(R.string.settings_editor_builtin_custom_tag)
    val builtinMetadataSummary = stringResource(R.string.tag_editor_builtin_custom_tag_summary)
    val lyricoSummary = stringResource(R.string.tag_editor_lyrico_summary)
    val lunabeatMetadataLabel = stringResource(R.string.settings_editor_lunabeat_metadata)
    val lunabeatMetadataSummary = stringResource(R.string.tag_editor_lunabeat_metadata_summary)
    val musicTagLabel = stringResource(R.string.settings_editor_music_tag)
    val musicTagSummary = stringResource(R.string.tag_editor_music_tag_summary)
    val spotiflacLabel = stringResource(R.string.settings_editor_spotiflac)
    val spotiflacSummary = stringResource(R.string.tag_editor_spotiflac_summary)
    val builtinLyricTimingLabel = stringResource(R.string.settings_editor_builtin_lyric_timing)
    val builtinLyricTimingSummary = stringResource(R.string.tag_editor_builtin_lyric_timing_summary)
    val lunabeatLyricTimingLabel = stringResource(R.string.settings_editor_lunabeat_lyric_timing)
    val lunabeatLyricTimingSummary = stringResource(R.string.tag_editor_lunabeat_lyric_timing_summary)
    val spectrumBuiltinLabel = stringResource(R.string.settings_spectrum_builtin)
    val spectrumAspectProLabel = stringResource(R.string.settings_spectrum_aspect_pro)
    val spectrumKaspekLabel = stringResource(R.string.settings_spectrum_kaspek)
    val spectrumSaltLabel = stringResource(R.string.settings_spectrum_salt)

    fun labelAndSummary(id: String): Pair<String, String?> {
        customApps.firstOrNull { it.id == id }?.let { return it.label to it.packageName }
        return when (category) {
            ExternalAudioToolSettingsCategory.Metadata -> when (id) {
                TagEditorOptionIds.BUILTIN_CUSTOM_TAG ->
                    builtinMetadataLabel to builtinMetadataSummary
                TagEditorOptionIds.LYRICO ->
                    "Lyrico" to lyricoSummary
                TagEditorOptionIds.LUNABEAT_METADATA ->
                    lunabeatMetadataLabel to lunabeatMetadataSummary
                TagEditorOptionIds.MUSIC_TAG ->
                    musicTagLabel to musicTagSummary
                TagEditorOptionIds.SPOTIFLAC ->
                    spotiflacLabel to spotiflacSummary
                else -> id to null
            }
            ExternalAudioToolSettingsCategory.LyricTiming -> when (id) {
                TagEditorOptionIds.BUILTIN_LYRIC_TIMING ->
                    builtinLyricTimingLabel to builtinLyricTimingSummary
                TagEditorOptionIds.LUNABEAT_LYRIC_TIMING ->
                    lunabeatLyricTimingLabel to lunabeatLyricTimingSummary
                else -> id to null
            }
            ExternalAudioToolSettingsCategory.Spectrum -> when (id) {
                SpectrumViewerLauncher.BUILTIN -> spectrumBuiltinLabel to null
                SpectrumViewerLauncher.ASPECT_PRO -> spectrumAspectProLabel to null
                SpectrumViewerLauncher.KASPEK -> spectrumKaspekLabel to null
                SpectrumViewerLauncher.SALT -> spectrumSaltLabel to null
                else -> id to null
            }
        }
    }

    fun selectionItem(id: String, enabled: Boolean): ReorderableSelectionItem {
        val (label, summary) = labelAndSummary(id)
        return ReorderableSelectionItem(id = id, title = label, summary = summary, enabled = enabled)
    }

    val normalized = remember(config, defaultOrder) { config.normalized(defaultOrder) }
    val storedItems = remember(normalized, customApps, category) {
        normalized.order.map { id -> selectionItem(id, enabled = id !in normalized.hidden) }
    }
    val items = draftItems ?: storedItems
    val defaultItems = remember(defaultOrder, customApps, category) {
        defaultOrder.map { id -> selectionItem(id, enabled = true) }
    }

    var editorVisible by remember { mutableStateOf(false) }
    var editingApp by remember { mutableStateOf<ExternalAudioToolCustomApp?>(null) }
    var deleteCandidate by remember { mutableStateOf<ExternalAudioToolCustomApp?>(null) }
    var managerVisible by remember { mutableStateOf(false) }

    val title = stringResource(
        when (category) {
            ExternalAudioToolSettingsCategory.Metadata -> R.string.settings_metadata_editor
            ExternalAudioToolSettingsCategory.LyricTiming -> R.string.settings_lyric_timing_editor
            ExternalAudioToolSettingsCategory.Spectrum -> R.string.settings_spectrum_viewer
        }
    )

    fun persistLayout(selectedItems: List<ReorderableSelectionItem>, mode: ExternalAudioToolLaunchMode) {
        val visible = selectedItems.filter { it.enabled }.map { it.id }.toSet()
        val updated = ExternalAudioToolConfig(
            order = selectedItems.map { it.id },
            hidden = selectedItems.map { it.id }.filterNot(visible::contains).toSet(),
            launchMode = mode
        ).normalized(defaultOrder)
        scope.launch { settings.persistToolConfig(category, updated) }
    }

    fun saveCustomApps(updated: List<ExternalAudioToolCustomApp>) {
        scope.launch {
            settings.setExternalAudioToolCustomApps(encodeExternalAudioToolCustomApps(updated))
            // The stored layout only lists ids it already knew about. Without this the new app is
            // invisible until the sheet is reopened, because normalized() drops unknown ids.
            val order = defaultToolOrder(category, updated)
            val current = draftItems ?: storedItems
            val next = ExternalAudioToolConfig(
                order = current.map { it.id }.filter { id -> id in order },
                hidden = current.filter { !it.enabled }.map { it.id }.toSet(),
                launchMode = launchMode
            ).normalized(order)
            settings.persistToolConfig(category, next)
        }
    }

    ReorderableSelectionSheet(
        show = true,
        title = title,
        subtitle = stringResource(R.string.settings_external_tool_sheet_summary),
        items = items,
        defaultItems = defaultItems,
        minSelectCount = 1,
        onDismissRequest = onDismissRequest,
        onReset = { draftLaunchMode = defaultLaunchMode },
        onSave = { selectedItems ->
            // Drop the draft after writing so the sheet follows storage again instead of pinning
            // a snapshot that would hide later changes (for example a newly added custom app).
            draftItems = null
            draftLaunchMode = null
            persistLayout(selectedItems, launchMode)
        },
        footerContent = { currentItems ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_external_tool_launch_mode),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                EllaCheckOptionGroup(
                    options = listOf(
                        ExternalAudioToolLaunchMode.CurrentTask to stringResource(R.string.settings_external_tool_launch_current_task),
                        ExternalAudioToolLaunchMode.NewTask to stringResource(R.string.settings_external_tool_launch_new_task),
                        ExternalAudioToolLaunchMode.NewTaskExcludeRecents to stringResource(R.string.settings_external_tool_launch_new_task_exclude_recents)
                    ),
                    selected = launchMode,
                    onSelect = { draftLaunchMode = it }
                )

                Spacer(modifier = Modifier.height(4.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { managerVisible = true },
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    colors = ellaOverlayCardColors()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = EllaIcons.Add,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text(
                                text = stringResource(R.string.settings_external_tool_manage_custom_apps),
                                color = MiuixTheme.colorScheme.primary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.settings_external_tool_custom_apps_manage_summary),
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                }
            }
        }
    )

    if (managerVisible) {
        ExternalAudioToolCustomAppManagerSheet(
            apps = customApps,
            onDismissRequest = { managerVisible = false },
            onEdit = {
                editingApp = it
                managerVisible = false
                editorVisible = true
            },
            onDelete = {
                deleteCandidate = it
                managerVisible = false
            },
            onAdd = {
                editingApp = null
                managerVisible = false
                editorVisible = true
            }
        )
    }

    if (editorVisible) {
        ExternalAudioToolCustomAppEditorDialog(
            initial = editingApp,
            onDismiss = { editorVisible = false },
            onSave = { app ->
                val updated = if (editingApp == null) {
                    customApps.filterNot { it.id == app.id } + app
                } else {
                    customApps.map { if (it.id == editingApp?.id) app else it }
                }
                saveCustomApps(updated)
                editorVisible = false
            }
        )
    }

    deleteCandidate?.let { candidate ->
        ConfirmDangerDialog(
            show = true,
            title = stringResource(R.string.settings_external_tool_delete_custom_app_title),
            message = stringResource(R.string.settings_external_tool_delete_custom_app_message, candidate.label),
            onDismiss = { deleteCandidate = null },
            onConfirm = {
                saveCustomApps(customApps.filterNot { it.id == candidate.id })
                deleteCandidate = null
            }
        )
    }
}

/**
 * Lists the user's custom apps in a scrollable sheet. It replaces the card stack that used to sit in
 * the layout sheet's footer, where every card after the first was clipped by the sheet height.
 */
@Composable
private fun ExternalAudioToolCustomAppManagerSheet(
    apps: List<ExternalAudioToolCustomApp>,
    onDismissRequest: () -> Unit,
    onEdit: (ExternalAudioToolCustomApp) -> Unit,
    onDelete: (ExternalAudioToolCustomApp) -> Unit,
    onAdd: () -> Unit
) {
    EllaMiuixBottomSheet(
        show = true,
        enableNestedScroll = false,
        title = stringResource(R.string.settings_external_tool_manage_custom_apps),
        onDismissRequest = onDismissRequest
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (apps.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.settings_external_tool_custom_apps_empty),
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
            }
            items(apps, key = { it.id }) { app ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ellaOverlayCardColors()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = app.packageName,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = app.className,
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { onEdit(app) }) {
                            Icon(
                                imageVector = EllaIcons.Edit,
                                contentDescription = stringResource(R.string.settings_external_tool_edit_custom_app),
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(onClick = { onDelete(app) }) {
                            Icon(
                                imageVector = EllaIcons.Delete,
                                contentDescription = stringResource(R.string.common_delete),
                                tint = MiuixTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            item(key = "add") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onAdd),
                    cornerRadius = 16.dp,
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    colors = ellaOverlayCardColors()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = EllaIcons.Add,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.settings_external_tool_add_custom_app),
                            color = MiuixTheme.colorScheme.primary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExternalAudioToolCustomAppEditorDialog(
    initial: ExternalAudioToolCustomApp?,
    onDismiss: () -> Unit,
    onSave: (ExternalAudioToolCustomApp) -> Unit
) {
    var label by remember(initial) { mutableStateOf(initial?.label.orEmpty()) }
    var packageName by remember(initial) { mutableStateOf(initial?.packageName.orEmpty()) }
    var className by remember(initial) { mutableStateOf(initial?.className.orEmpty()) }
    val valid = label.isNotBlank() && packageName.isNotBlank() && className.isNotBlank()
    EllaMiuixDialog(
        show = true,
        title = stringResource(
            if (initial == null) R.string.settings_external_tool_add_custom_app
            else R.string.settings_external_tool_edit_custom_app
        ),
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier.padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TextField(
                value = label,
                onValueChange = { label = it },
                label = stringResource(R.string.settings_external_tool_app_label),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = packageName,
                onValueChange = { packageName = it },
                label = stringResource(R.string.settings_external_tool_app_package),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            TextField(
                value = className,
                onValueChange = { className = it },
                label = stringResource(R.string.settings_external_tool_app_class),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            EllaMiuixDialogActions(
                cancelText = stringResource(R.string.common_cancel),
                confirmText = stringResource(R.string.common_save),
                confirmEnabled = valid,
                onCancel = onDismiss,
                onConfirm = {
                    val trimmedLabel = label.trim()
                    val trimmedPackage = packageName.trim()
                    val trimmedClass = className.trim().let { entered ->
                        if (entered.startsWith(".")) trimmedPackage + entered else entered
                    }
                    val id = initial?.id ?: "custom_" + stableExternalAudioToolCustomId(trimmedLabel, trimmedPackage, trimmedClass)
                    onSave(
                        ExternalAudioToolCustomApp(
                            id = id,
                            label = trimmedLabel,
                            packageName = trimmedPackage,
                            className = trimmedClass
                        )
                    )
                }
            )
        }
    }
}
