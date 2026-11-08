package com.ella.music.ui.settings

import com.ella.music.ui.components.EllaIcons
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.data.repository.MusicRepository
import com.ella.music.data.ai.AiProviderClient
import com.ella.music.data.ai.OpenAiSongInterpretationConfig
import com.ella.music.data.ai.resolveAiApiProtocol
import com.ella.music.ui.components.TagEditorOptionIds
import com.ella.music.ui.components.ellaOverlayCardColor
import com.ella.music.ui.components.SpectrumViewerLauncher
import com.ella.music.ui.components.EllaMiuixBottomSheet
import com.ella.music.ui.components.EllaMiuixDialog
import com.ella.music.ui.components.EllaMiuixDialogActions
import com.ella.music.ui.components.SettingsEditSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SettingsHomeCustomizeSection(
    highlightKey: String? = null,
    onOpenHomeDisplay: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val homeFeatureWallpaperUri by settingsManager.homeFeatureWallpaperUri.collectAsStateSeeded(initial = "")
    val continuePlaybackRowVisible by settingsManager.continuePlaybackRowVisible.collectAsStateSeeded(initial = true)
    val categoryContinuePlaybackRowVisible by settingsManager.categoryContinuePlaybackRowVisible.collectAsStateSeeded(initial = true)
    val homeFeatureWallpaperPicker = rememberAppearanceImagePicker(
        currentUri = homeFeatureWallpaperUri,
        imageName = "home_feature_wallpaper",
        cropTitle = stringResource(R.string.settings_home_feature_wallpaper),
        enableCrop = true,
        defaultRatio = 16f / 9f,
        onImagePersisted = settingsManager::setHomeFeatureWallpaperUri
    )

    SmallTitle(text = stringResource(R.string.settings_home_customize))

    SettingsCardGroup(highlight = highlightKey == "home_customize") {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_home_feature_wallpaper) {
            ArrowPreference(
                title = stringResource(R.string.settings_home_feature_wallpaper),
                summary = stringResource(
                    if (homeFeatureWallpaperUri.isBlank()) {
                        R.string.settings_home_feature_wallpaper_summary_empty
                    } else {
                        R.string.settings_home_feature_wallpaper_summary_set
                    }
                ),
                onClick = { homeFeatureWallpaperPicker.launch(arrayOf("image/*")) }
            )
            } // search-anchor:end

            if (homeFeatureWallpaperUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_home_feature_wallpaper_remove)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_home_feature_wallpaper_remove) {
                ArrowPreference(
                    title = stringResource(R.string.settings_home_feature_wallpaper_remove),
                    summary = stringResource(R.string.settings_home_feature_wallpaper_remove_summary),
                    onClick = {
                        scope.launch {
                            context.deletePersistedCustomImage(homeFeatureWallpaperUri)
                            settingsManager.setHomeFeatureWallpaperUri("")
                        }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_continue_playback_row) {
            SwitchPreference(
                title = stringResource(R.string.settings_continue_playback_row),
                summary = stringResource(R.string.settings_library_continue_playback_row_summary),
                checked = continuePlaybackRowVisible,
                onCheckedChange = {
                    scope.launch { settingsManager.setContinuePlaybackRowVisible(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_category_continue_playback_row) {
            SwitchPreference(
                title = stringResource(R.string.settings_category_continue_playback_row),
                summary = stringResource(R.string.settings_category_continue_playback_row_summary),
                checked = categoryContinuePlaybackRowVisible,
                onCheckedChange = {
                    scope.launch { settingsManager.setCategoryContinuePlaybackRowVisible(it) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_home_display_items) {
            ArrowPreference(
                title = stringResource(R.string.settings_home_display_items),
                summary = stringResource(R.string.settings_home_display_items_summary),
                onClick = onOpenHomeDisplay
            )
            } // search-anchor:end

        }
    }
}

@Composable
internal fun SettingsLibrarySourceSection(
    highlightKey: String? = null,
    onOpenScanFolders: (() -> Unit)?,
    onOpenNavidromeConfig: (() -> Unit)? = null,
    onOpenOpenSubsonicConfig: (() -> Unit)? = null,
    onOpenEmbyConfig: (() -> Unit)? = null,
    onOpenWebDavConfig: (() -> Unit)? = null,
    onOpenSmbConfig: (() -> Unit)? = null,
    onOpenTransferConfig: ((String) -> Unit)? = null,
    onOpenSourcePlugins: (() -> Unit)? = null,
    mainViewModel: com.ella.music.viewmodel.MainViewModel? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val librarySource by settingsManager.librarySource.collectAsStateSeeded(initial = "")
    var showNeteaseAccount by remember { mutableStateOf(false) }
    val installedSourcePlugins by com.ella.music.data.sourceplugin.SourcePluginRegistry
        .plugins(context).collectAsStateSeeded(initial = emptyList())
    var pluginAccountTarget by remember {
        mutableStateOf<com.ella.music.data.sourceplugin.SourcePluginConfig?>(null)
    }
    pluginAccountTarget?.let { target ->
        com.ella.music.ui.online.SourcePluginAccountSheet(
            target, onDismiss = { pluginAccountTarget = null }, mainViewModel = mainViewModel
        )
    }
    val neteaseSearchRequest = SettingsSearchFocus.request
    LaunchedEffect(neteaseSearchRequest) {
        if (neteaseSearchRequest?.sheet == "netease_quality") showNeteaseAccount = true
    }
    if (showNeteaseAccount) {
        com.ella.music.ui.online.NeteaseAccountScreen(onDismiss = { showNeteaseAccount = false }, mainViewModel = mainViewModel)
    }
    val librarySourceOptions = listOf(
        SettingsManager.LIBRARY_SOURCE_LOCAL to stringResource(R.string.settings_library_source_local),
        SettingsManager.LIBRARY_SOURCE_NETEASE to stringResource(R.string.netease_title),
        SettingsManager.LIBRARY_SOURCE_NAVIDROME to stringResource(R.string.remote_source_navidrome),
        SettingsManager.LIBRARY_SOURCE_OPENSUBSONIC to stringResource(R.string.remote_source_opensubsonic),
        SettingsManager.LIBRARY_SOURCE_EMBY to stringResource(R.string.remote_source_emby),
        SettingsManager.LIBRARY_SOURCE_WEBDAV to stringResource(R.string.webdav_library_title),
        SettingsManager.LIBRARY_SOURCE_SMB to stringResource(R.string.smb_title),
        SettingsManager.LIBRARY_SOURCE_FTP to stringResource(R.string.ftp_library_title),
        SettingsManager.LIBRARY_SOURCE_SFTP to stringResource(R.string.sftp_library_title)
    ) + installedSourcePlugins.map {
        com.ella.music.data.sourceplugin.sourcePluginSourceKey(it.id) to it.name
    }
    val librarySourceEntries = librarySourceOptions.map { DropdownItem(title = it.second) }
    val selectedLibrarySourceIndex = librarySourceOptions
        .indexOfFirst { it.first == librarySource }
        .takeIf { it >= 0 } ?: 0

    SmallTitle(text = stringResource(R.string.settings_library_source))

    SettingsCardGroup(highlight = highlightKey == "library_source") {
        Column {
            SettingsFocusAnchor(active = highlightKey == "library_source") {
                if (librarySource.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_library_source)) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_library_source) {
                    EllaSpinnerPreference(
                        title = stringResource(R.string.settings_library_source),
                        summary = stringResource(R.string.settings_library_source_summary),
                        items = librarySourceEntries,
                        selectedIndex = selectedLibrarySourceIndex,
                        onSelectedIndexChange = { index ->
                            librarySourceOptions.getOrNull(index)?.first?.let { source ->
                                if (source == SettingsManager.LIBRARY_SOURCE_NETEASE &&
                                    !com.ella.music.data.netease.NeteaseAccountStore.getInstance(context).account.value.loggedIn) {
                                    showNeteaseAccount = true
                                }
                                if (mainViewModel != null) {
                                    mainViewModel.setLibrarySource(source)
                                } else {
                                    scope.launch { settingsManager.setLibrarySource(source) }
                                }
                            }
                        }
                    )
                    } // search-anchor:end

                }
            }
            when (librarySource.ifBlank { SettingsManager.LIBRARY_SOURCE_LOCAL }) {
                SettingsManager.LIBRARY_SOURCE_LOCAL -> SettingsSearchAnchor(R.string.settings_scan_folders) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.settings_scan_folders) {
                    ArrowPreference(
                        title = stringResource(R.string.settings_scan_folders),
                        summary = stringResource(R.string.settings_scan_folders_summary),
                        onClick = { onOpenScanFolders?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_NETEASE -> SettingsSearchAnchor(R.string.netease_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.netease_title) {
                    ArrowPreference(
                        title = stringResource(R.string.netease_title),
                        summary = stringResource(R.string.netease_summary),
                        onClick = { showNeteaseAccount = true }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_NAVIDROME -> SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    ArrowPreference(
                        title = stringResource(R.string.remote_server_manage_title, stringResource(R.string.remote_source_navidrome)),
                        summary = stringResource(R.string.remote_server_manage_navidrome_summary),
                        onClick = { onOpenNavidromeConfig?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_OPENSUBSONIC -> SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    ArrowPreference(
                        title = stringResource(R.string.remote_server_manage_title, stringResource(R.string.remote_source_opensubsonic)),
                        summary = stringResource(R.string.remote_server_manage_opensubsonic_summary),
                        onClick = { onOpenOpenSubsonicConfig?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_EMBY -> SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.remote_server_manage_title) {
                    ArrowPreference(
                        title = stringResource(R.string.remote_server_manage_title, stringResource(R.string.remote_source_emby)),
                        summary = stringResource(R.string.remote_server_manage_emby_summary),
                        onClick = { onOpenEmbyConfig?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_WEBDAV -> SettingsSearchAnchor(R.string.webdav_settings) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.webdav_settings) {
                    ArrowPreference(
                        title = stringResource(R.string.webdav_settings),
                        summary = stringResource(R.string.file_library_summary),
                        onClick = { onOpenWebDavConfig?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_SMB -> SettingsSearchAnchor(R.string.smb_settings) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.smb_settings) {
                    ArrowPreference(
                        title = stringResource(R.string.smb_settings),
                        summary = stringResource(R.string.file_library_summary),
                        onClick = { onOpenSmbConfig?.invoke() }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_FTP -> SettingsSearchAnchor(R.string.ftp_library_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.ftp_library_title) {
                    ArrowPreference(
                        title = stringResource(R.string.ftp_library_title),
                        summary = stringResource(R.string.file_library_summary),
                        onClick = { onOpenTransferConfig?.invoke(SettingsManager.LIBRARY_SOURCE_FTP) }
                    )
                    } // search-anchor:end
                }
                SettingsManager.LIBRARY_SOURCE_SFTP -> SettingsSearchAnchor(R.string.sftp_library_title) {
                    // search-anchor:start
                    SettingsSearchAnchor(R.string.sftp_library_title) {
                    ArrowPreference(
                        title = stringResource(R.string.sftp_library_title),
                        summary = stringResource(R.string.file_library_summary),
                        onClick = { onOpenTransferConfig?.invoke(SettingsManager.LIBRARY_SOURCE_SFTP) }
                    )
                    } // search-anchor:end
                }
                else -> {
                    if (com.ella.music.data.sourceplugin.isSourcePluginKey(librarySource)) {
                        val plugin = installedSourcePlugins.firstOrNull {
                            it.id == com.ella.music.data.sourceplugin.sourcePluginKeyOf(librarySource)
                        }
                        ArrowPreference(
                            title = plugin?.name ?: stringResource(R.string.source_plugin_settings_title),
                            summary = stringResource(R.string.source_plugin_account_summary, plugin?.author.orEmpty()),
                            onClick = { plugin?.let { pluginAccountTarget = it } }
                        )
                    }
                }
            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.source_plugin_manage_entry) {
            ArrowPreference(
                title = stringResource(R.string.source_plugin_manage_entry),
                summary = stringResource(R.string.source_plugin_settings_summary),
                onClick = { onOpenSourcePlugins?.invoke() }
            )
            } // search-anchor:end
        }
    }
}

@Composable
internal fun SettingsAiInterpretationSection(
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val openAiApiKey by settingsManager.openAiApiKey.collectAsStateSeeded(initial = "")
    val openAiBaseUrl by settingsManager.openAiBaseUrl.collectAsStateSeeded(initial = SettingsManager.DEFAULT_OPENAI_BASE_URL)
    val openAiModel by settingsManager.openAiModel.collectAsStateSeeded(initial = SettingsManager.DEFAULT_OPENAI_MODEL)
    val aiApiProtocol by settingsManager.aiApiProtocol.collectAsState(
        initial = SettingsManager.AI_API_PROTOCOL_COMPATIBLE
    )
    var fetchingModels by remember { mutableStateOf(false) }
    var modelSheetVisible by remember { mutableStateOf(false) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    val protocolLabels = listOf(
        stringResource(R.string.settings_ai_protocol_compatible),
        stringResource(R.string.settings_ai_protocol_anthropic)
    )
    val protocolEntries = remember(protocolLabels) { protocolLabels.map { DropdownItem(title = it) } }
    val selectedProtocol = aiApiProtocol.coerceIn(protocolLabels.indices)
    val canFetchModels = openAiApiKey.isNotBlank() && openAiBaseUrl.isNotBlank() && !fetchingModels

    SmallTitle(text = stringResource(R.string.settings_ai_interpretation))

    SettingsCardGroup(highlight = highlightKey == "ai") {
        Column {
            SettingsFocusAnchor(active = highlightKey == "ai") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_ai_api_key) {
                SplitSettingTextField(
                    label = stringResource(R.string.settings_ai_api_key),
                    value = openAiApiKey,
                    summary = stringResource(R.string.settings_openai_api_key_summary),
                    isPassword = true,
                    singleLine = true,
                    onValueChange = { value -> scope.launch { settingsManager.setOpenAiApiKey(value) } }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_ai_base_url) {
            SplitSettingTextField(
                label = stringResource(R.string.settings_ai_base_url),
                value = openAiBaseUrl,
                summary = stringResource(R.string.settings_openai_base_url_summary),
                singleLine = true,
                onValueChange = { value -> scope.launch { settingsManager.setOpenAiBaseUrl(value) } }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_ai_protocol) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_ai_protocol),
                summary = protocolLabels[selectedProtocol],
                items = protocolEntries,
                selectedIndex = selectedProtocol,
                onSelectedIndexChange = { index ->
                    scope.launch { settingsManager.setAiApiProtocol(index) }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_openai_model) {
            SplitSettingTextField(
                label = stringResource(R.string.settings_openai_model),
                value = openAiModel,
                summary = stringResource(R.string.settings_openai_model_summary, SettingsManager.DEFAULT_OPENAI_MODEL),
                singleLine = true,
                endAction = {
                    IconButton(
                        onClick = {
                            if (!canFetchModels) return@IconButton
                            fetchingModels = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        AiProviderClient(context).listModels(
                                            OpenAiSongInterpretationConfig(
                                                apiKey = openAiApiKey,
                                                baseUrl = openAiBaseUrl,
                                                model = openAiModel,
                                                protocol = resolveAiApiProtocol(aiApiProtocol, openAiBaseUrl)
                                            )
                                        )
                                    }
                                }.onSuccess { models ->
                                    fetchedModels = models
                                    if (models.isEmpty()) {
                                        Toast.makeText(
                                            context,
                                            R.string.settings_ai_models_empty,
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        modelSheetVisible = true
                                    }
                                }.onFailure { error ->
                                    Toast.makeText(
                                        context,
                                        error.message.orEmpty().ifBlank {
                                            context.getString(R.string.settings_ai_models_fetch_failed)
                                        },
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                                fetchingModels = false
                            }
                        },
                        enabled = canFetchModels
                    ) {
                        Icon(
                            imageVector = EllaIcons.Search,
                            contentDescription = stringResource(R.string.settings_ai_fetch_models),
                            tint = if (canFetchModels) {
                                MiuixTheme.colorScheme.primary
                            } else {
                                MiuixTheme.colorScheme.onSurfaceVariantSummary
                            }
                        )
                    }
                },
                onValueChange = { value -> scope.launch { settingsManager.setOpenAiModel(value) } }
            )
            } // search-anchor:end

        }
    }

    EllaMiuixBottomSheet(
        show = modelSheetVisible,
        title = stringResource(R.string.settings_ai_select_model),
        onDismissRequest = { modelSheetVisible = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            fetchedModels.forEach { modelId ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    colors = CardDefaults.defaultColors(
                        color = ellaOverlayCardColor()
                    )
                ) {
                    BasicComponent(
                        title = modelId,
                        onClick = {
                            scope.launch { settingsManager.setOpenAiModel(modelId) }
                            modelSheetVisible = false
                        }
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsMcpSection(
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val mcpServerEnabled by settingsManager.mcpServerEnabled.collectAsStateSeeded(initial = false)
    val webMusicServerEnabled by settingsManager.webMusicServerEnabled.collectAsStateSeeded(initial = false)
    val uriHandler = LocalUriHandler.current
    val webAddresses = remember(webMusicServerEnabled) {
        if (webMusicServerEnabled) com.ella.music.web.WebMusicService.accessAddresses() else emptyList()
    }

    SmallTitle(text = stringResource(R.string.settings_mcp_server))

    SettingsCardGroup(highlight = highlightKey == "mcp") {
        Column {
            SettingsFocusAnchor(active = highlightKey == "mcp") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_mcp_server) {
                SwitchPreference(
                    title = stringResource(R.string.settings_mcp_server),
                    summary = stringResource(R.string.settings_mcp_server_summary),
                    checked = mcpServerEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setMcpServerEnabled(enabled)
                            if (enabled) {
                                com.ella.music.mcp.McpServerService.start(context)
                            } else {
                                com.ella.music.mcp.McpServerService.stop(context)
                            }
                        }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_mcp_auth_token) {
            ArrowPreference(
                title = stringResource(R.string.settings_mcp_auth_token),
                summary = stringResource(R.string.settings_mcp_auth_token_summary),
                onClick = {
                    val token = com.ella.music.mcp.McpServerService.getOrCreateAuthToken(context)
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Halcyon MCP bearer token", "Bearer $token"))
                    Toast.makeText(context, R.string.settings_mcp_auth_token_copied, Toast.LENGTH_SHORT).show()
                }
            )
            } // search-anchor:end

        }
    }

    SmallTitle(text = stringResource(R.string.web_music_beta_title))
    SettingsCardGroup(highlight = highlightKey == "web_music") {
        Column {
            SettingsFocusAnchor(active = highlightKey == "web_music") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.web_music_beta_title) {
                SwitchPreference(
                    title = stringResource(R.string.web_music_beta_title),
                    summary = stringResource(R.string.web_music_beta_summary),
                    checked = webMusicServerEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            settingsManager.setWebMusicServerEnabled(enabled)
                            if (enabled) {
                                if (!com.ella.music.web.WebMusicService.start(context)) {
                                    settingsManager.setWebMusicServerEnabled(false)
                                    android.widget.Toast.makeText(
                                        context,
                                        R.string.web_music_beta_start_failed,
                                        android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                com.ella.music.web.WebMusicService.stop(context)
                            }
                        }
                    }
                )
                } // search-anchor:end

            }
            if (webMusicServerEnabled /* search-reveal */ || SettingsSearchFocus.reveals(R.string.web_music_beta_address)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.web_music_beta_address) {
                ArrowPreference(
                    title = stringResource(R.string.web_music_beta_address),
                    summary = webAddresses.joinToString("\n")
                        .ifBlank { stringResource(R.string.web_music_beta_address_unavailable) },
                    onClick = { webAddresses.firstOrNull()?.let(uriHandler::openUri) }
                )
                } // search-anchor:end

            }
        }
    }
}

@Composable
internal fun SettingsLastFmSection(
    highlightKey: String? = null,
    onOpenLastFmSettings: () -> Unit
) {
    SmallTitle(text = stringResource(R.string.settings_lastfm))
    SettingsCardGroup(highlight = highlightKey == "lastfm") {
        // search-anchor:start
        SettingsSearchAnchor(R.string.settings_lastfm) {
        ArrowPreference(
            title = stringResource(R.string.settings_lastfm),
            summary = stringResource(R.string.settings_lastfm_summary),
            onClick = onOpenLastFmSettings
        )
        } // search-anchor:end

    }
}

@Composable
internal fun SettingsLyricShareSection(
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val lyricShareCustomInfo by settingsManager.lyricShareCustomInfo.collectAsStateSeeded(initial = "")
    val lyricShareExportFolderUri by settingsManager.lyricShareExportFolderUri.collectAsStateSeeded(initial = "")
    val lyricShareExportFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(uri, readWrite) }
        scope.launch { settingsManager.setLyricShareExportFolderUri(uri.toString()) }
        Toast.makeText(context, context.getString(R.string.settings_lyric_share_folder_saved), Toast.LENGTH_SHORT).show()
    }

    SmallTitle(text = stringResource(R.string.settings_lyric_share_card))

    SettingsCardGroup(highlight = highlightKey == "lyric_share") {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_share_custom_info) {
            SplitSettingTextField(
                label = stringResource(R.string.settings_lyric_share_custom_info),
                value = lyricShareCustomInfo,
                summary = stringResource(R.string.settings_lyric_share_custom_info_summary),
                onValueChange = { value -> scope.launch { settingsManager.setLyricShareCustomInfo(value) } }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_share_folder) {
            ArrowPreference(
                title = stringResource(R.string.settings_lyric_share_folder),
                summary = if (lyricShareExportFolderUri.isBlank()) {
                    stringResource(R.string.settings_lyric_share_folder_summary)
                } else {
                    stringResource(R.string.settings_lyric_share_folder_selected)
                },
                onClick = { lyricShareExportFolderPicker.launch(null) }
            )
            } // search-anchor:end

            if (lyricShareExportFolderUri.isNotBlank() /* search-reveal */ || SettingsSearchFocus.reveals(R.string.settings_lyric_share_folder_remove)) {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_lyric_share_folder_remove) {
                ArrowPreference(
                    title = stringResource(R.string.settings_lyric_share_folder_remove),
                    summary = stringResource(R.string.settings_lyric_share_folder_remove_summary),
                    onClick = {
                        scope.launch { settingsManager.setLyricShareExportFolderUri("") }
                        Toast.makeText(context, context.getString(R.string.settings_lyric_share_folder_cleared), Toast.LENGTH_SHORT).show()
                    }
                )
                } // search-anchor:end

            }
        }
    }
}

@Composable
internal fun SettingsTagScrapingSection(
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val metadataEditorId by settingsManager.metadataEditorId.collectAsStateSeeded(initial = TagEditorOptionIds.ASK_EACH_TIME)
    val lyricTimingEditorId by settingsManager.lyricTimingEditorId.collectAsStateSeeded(initial = TagEditorOptionIds.ASK_EACH_TIME)
    val spectrumViewerId by settingsManager.spectrumViewerId.collectAsStateSeeded(initial = SpectrumViewerLauncher.BUILTIN)
    val customFieldLabels by settingsManager.customFieldLabels.collectAsStateSeeded(initial = "")
    var showCustomFieldLabelsEditor by remember { mutableStateOf(false) }

    val metadataEditorOptions = com.ella.music.ui.player.metadataEditorOptions()
    val lyricTimingEditorOptions = com.ella.music.ui.player.lyricTimingEditorOptions()
    val spectrumViewerOptions = com.ella.music.ui.player.spectrumViewerOptions()
    val metadataEditorIndex = metadataEditorOptions
        .indexOfFirst { it.first == metadataEditorId }
        .takeIf { it >= 0 }
        ?: 0
    val lyricTimingEditorIndex = lyricTimingEditorOptions
        .indexOfFirst { it.first == lyricTimingEditorId }
        .takeIf { it >= 0 }
        ?: 0
    val spectrumViewerIndex = spectrumViewerOptions.indexOfFirst { it.first == spectrumViewerId }.takeIf { it >= 0 } ?: 0
    val metadataEditorEntries = remember(metadataEditorOptions) {
        metadataEditorOptions.map { DropdownItem(title = it.second) }
    }
    val lyricTimingEditorEntries = remember(lyricTimingEditorOptions) {
        lyricTimingEditorOptions.map { DropdownItem(title = it.second) }
    }
    val spectrumViewerEntries = remember(spectrumViewerOptions) {
        spectrumViewerOptions.map { DropdownItem(title = it.second) }
    }

    SmallTitle(text = stringResource(R.string.settings_tag_scraping))

    SettingsCardGroup(highlight = highlightKey == "tag_scraping") {
        Column {


            SettingsFocusAnchor(active = highlightKey == "tag_scraping") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_metadata_editor) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_metadata_editor),
                    summary = stringResource(R.string.settings_metadata_editor_summary),
                    items = metadataEditorEntries,
                    selectedIndex = metadataEditorIndex,
                    onSelectedIndexChange = { index ->
                        scope.launch {
                            settingsManager.setMetadataEditorId(
                                metadataEditorOptions.getOrNull(index)?.first.orEmpty()
                            )
                        }
                    }
                )
                } // search-anchor:end

            }
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_lyric_timing_editor) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_lyric_timing_editor),
                summary = stringResource(R.string.settings_lyric_timing_editor_summary),
                items = lyricTimingEditorEntries,
                selectedIndex = lyricTimingEditorIndex,
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setLyricTimingEditorId(
                            lyricTimingEditorOptions.getOrNull(index)?.first.orEmpty()
                        )
                    }
                }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_custom_field_labels) {
            ArrowPreference(
                title = stringResource(R.string.settings_custom_field_labels),
                summary = stringResource(R.string.settings_custom_field_labels_summary),
                onClick = { showCustomFieldLabelsEditor = true }
            )
            } // search-anchor:end

            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_spectrum_viewer) {
            EllaSpinnerPreference(
                title = stringResource(R.string.settings_spectrum_viewer),
                summary = stringResource(R.string.settings_spectrum_viewer_summary),
                items = spectrumViewerEntries,
                selectedIndex = spectrumViewerIndex,
                onSelectedIndexChange = { index ->
                    scope.launch {
                        settingsManager.setSpectrumViewerId(spectrumViewerOptions.getOrNull(index)?.first.orEmpty())
                    }
                }
            )
            } // search-anchor:end

        }
    }
    if (showCustomFieldLabelsEditor) {
        var draft by rememberSaveable(customFieldLabels) { mutableStateOf(customFieldLabels) }
        SettingsEditSheet(
            show = true,
            title = stringResource(R.string.settings_custom_field_labels),
            subtitle = stringResource(R.string.settings_custom_field_labels_summary),
            onDismissRequest = { showCustomFieldLabelsEditor = false },
            onSave = {
                scope.launch { settingsManager.setCustomFieldLabels(draft) }
                showCustomFieldLabelsEditor = false
            }
        ) {
            TextField(
                value = draft,
                onValueChange = { draft = it },
                label = stringResource(R.string.settings_custom_field_labels),
                singleLine = false,
                minLines = 6,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
        }
    }
}


private enum class ScanAdvancedSheet {
    SplitRules,
    SearchScope,
    AlbumMerge
}

@Composable
internal fun SettingsScanSection(
    highlightKey: String? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val autoScanLocalPlaylists by settingsManager.autoScanLocalPlaylists.collectAsStateSeeded(initial = false)
    val coldStartAutoScan by settingsManager.coldStartAutoScan.collectAsStateSeeded(initial = SettingsManager.DEFAULT_COLD_START_AUTO_SCAN)
    val minDurationSec by settingsManager.minDurationSec.collectAsStateSeeded(initial = 15)
    val filterVideoFiles by settingsManager.filterVideoFiles.collectAsStateSeeded(initial = true)
    val folderNameAsAlbumWhenMissing by settingsManager.folderNameAsAlbumWhenMissing.collectAsStateSeeded(initial = false)
    var confirmAutoPlaylistScan by remember { mutableStateOf(false) }
    val artistSeparators by settingsManager.artistSeparators.collectAsState(
        initial = SettingsManager.DEFAULT_ARTIST_SEPARATORS
    )
    val artistProtectedNames by settingsManager.artistProtectedNames.collectAsStateSeeded(initial = "")
    val parseFeaturedArtists by settingsManager.parseFeaturedArtists.collectAsStateSeeded(initial = false)
    val genreSeparators by settingsManager.genreSeparators.collectAsState(
        initial = SettingsManager.DEFAULT_GENRE_SEPARATORS
    )
    val genreProtectedNames by settingsManager.genreProtectedNames.collectAsStateSeeded(initial = "")
    val tagIgnoreCase by settingsManager.tagIgnoreCase.collectAsStateSeeded(initial = false)
    val albumMergeFields by settingsManager.albumMergeFields.collectAsState(
        initial = SettingsManager.DEFAULT_ALBUM_MERGE_FIELDS
    )
    val showAlbumArtists by settingsManager.showAlbumArtists.collectAsStateSeeded(initial = true)
    val showArtistIntroduction by settingsManager.showArtistIntroduction.collectAsStateSeeded(initial = true)
    val artistBioDownload by settingsManager.artistBioDownload.collectAsState(
        initial = SettingsManager.DEFAULT_ARTIST_BIO_DOWNLOAD
    )
    val searchAllCategoryTypes by settingsManager.searchAllCategoryTypes.collectAsState(
        initial = SettingsManager.SEARCH_ALL_CATEGORY_TYPES
    )
    val searchAllSongMatchTypes by settingsManager.searchAllSongMatchTypes.collectAsState(
        initial = SettingsManager.SEARCH_ALL_SONG_MATCH_TYPES
    )
    var activeSheet by remember { mutableStateOf<ScanAdvancedSheet?>(null) }
    LaunchedEffect(highlightKey) {
        activeSheet = when (highlightKey) {
            "artist_separators", "artist_protected_names", "genre_separators", "genre_protected_names" ->
                ScanAdvancedSheet.SplitRules
            "album_merge_fields" -> ScanAdvancedSheet.AlbumMerge
            "search_all_categories", "search_all_song_match_types" -> ScanAdvancedSheet.SearchScope
            else -> null
        }
    }

    SmallTitle(text = stringResource(R.string.settings_scan))

    // Keep the frequently used scan switches and the one duration slider visible. The rules,
    // search scope and storage pickers are secondary settings and live in focused sheets below.
    SettingsCardGroup(highlight = highlightKey == "scan") {
        Column {
            // search-anchor:start
            SettingsSearchAnchor(R.string.settings_cold_start_auto_scan) {
            SwitchPreference(
                title = stringResource(R.string.settings_cold_start_auto_scan),
                summary = stringResource(R.string.settings_cold_start_auto_scan_summary),
                checked = coldStartAutoScan,
                onCheckedChange = { enabled -> scope.launch { settingsManager.setColdStartAutoScan(enabled) } }
            )
            } // search-anchor:end

            SettingsFocusAnchor(active = highlightKey == "auto_scan_local_playlists") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_auto_scan_local_playlists) {
                SwitchPreference(
                    title = stringResource(R.string.settings_auto_scan_local_playlists),
                    summary = stringResource(R.string.settings_auto_scan_local_playlists_summary),
                    checked = autoScanLocalPlaylists,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            confirmAutoPlaylistScan = true
                        } else {
                            scope.launch { settingsManager.setAutoScanLocalPlaylists(false) }
                        }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "min_duration_filter") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_min_duration_filter) {
                SettingsIntSliderPreference(
                    title = stringResource(R.string.settings_min_duration_filter),
                    summary = stringResource(R.string.settings_min_duration_filter_summary, minDurationSec),
                    value = minDurationSec,
                    valueRange = 0..60,
                    valueText = stringResource(R.string.settings_seconds_value, minDurationSec.coerceIn(0, 60)),
                    onValueChange = { sec -> scope.launch { settingsManager.setMinDurationSec(sec) } }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "filter_video_files") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_filter_video_files) {
                SwitchPreference(
                    title = stringResource(R.string.settings_filter_video_files),
                    summary = stringResource(R.string.settings_filter_video_files_summary),
                    checked = filterVideoFiles,
                    onCheckedChange = { scope.launch { settingsManager.setFilterVideoFiles(it) } }
                )
                } // search-anchor:end

            }

            SettingsFocusAnchor(active = highlightKey == "folder_name_as_album_when_missing") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_folder_name_as_album_when_missing) {
                SwitchPreference(
                    title = stringResource(R.string.settings_folder_name_as_album_when_missing),
                    summary = stringResource(R.string.settings_folder_name_as_album_when_missing_summary),
                    checked = folderNameAsAlbumWhenMissing,
                    onCheckedChange = { scope.launch {
                        settingsManager.setFolderNameAsAlbumWhenMissing(it)
                        MusicRepository.getInstance(context).rematerializeFolderAlbumFallbacks()
                    } }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "tag_ignore_case") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_tag_ignore_case) {
                SwitchPreference(
                    title = stringResource(R.string.settings_tag_ignore_case),
                    summary = stringResource(R.string.settings_tag_ignore_case_summary),
                    checked = tagIgnoreCase,
                    onCheckedChange = { scope.launch { settingsManager.setTagIgnoreCase(it) } }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "show_album_artists") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_show_album_artists) {
                SwitchPreference(
                    title = stringResource(R.string.settings_show_album_artists),
                    summary = stringResource(R.string.settings_show_album_artists_summary),
                    checked = showAlbumArtists,
                    onCheckedChange = { scope.launch { settingsManager.setShowAlbumArtists(it) } }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "parse_featured_artists") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_parse_featured_artists) {
                SwitchPreference(
                    title = stringResource(R.string.settings_parse_featured_artists),
                    summary = stringResource(R.string.settings_parse_featured_artists_summary),
                    checked = parseFeaturedArtists,
                    onCheckedChange = { enabled ->
                        scope.launch { settingsManager.setParseFeaturedArtists(enabled) }
                    }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "show_artist_introduction") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_show_artist_introduction) {
                SwitchPreference(
                    title = stringResource(R.string.settings_show_artist_introduction),
                    summary = stringResource(R.string.settings_show_artist_introduction_summary),
                    checked = showArtistIntroduction,
                    onCheckedChange = { scope.launch { settingsManager.setShowArtistIntroduction(it) } }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "artist_bio_download") {
                val bioLabels = listOf(
                    stringResource(R.string.settings_artist_bio_download_always),
                    stringResource(R.string.settings_artist_bio_download_wifi),
                    stringResource(R.string.settings_artist_bio_download_never)
                )
                val selectedBio = SettingsManager.normalizeArtistBioDownload(artistBioDownload)
                    .coerceIn(bioLabels.indices)
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_artist_bio_download) {
                EllaSpinnerPreference(
                    title = stringResource(R.string.settings_artist_bio_download),
                    summary = stringResource(R.string.settings_artist_bio_download_summary),
                    items = bioLabels.map { DropdownItem(title = it) },
                    selectedIndex = selectedBio,
                    onSelectedIndexChange = { index ->
                        scope.launch { settingsManager.setArtistBioDownload(index) }
                    }
                )
                } // search-anchor:end

            }
            ArtistBiographyRuleSettings(settingsManager)
        }
    }

    EllaMiuixDialog(
        show = confirmAutoPlaylistScan,
        title = stringResource(R.string.settings_auto_scan_local_playlists_confirm_title),
        summary = stringResource(R.string.settings_auto_scan_local_playlists_confirm_summary),
        onDismissRequest = { confirmAutoPlaylistScan = false }
    ) {
        EllaMiuixDialogActions(
            cancelText = stringResource(R.string.common_cancel),
            confirmText = stringResource(R.string.common_confirm),
            onCancel = { confirmAutoPlaylistScan = false },
            onConfirm = {
                confirmAutoPlaylistScan = false
                scope.launch {
                    settingsManager.setAutoScanLocalPlaylists(true)
                    settingsManager.setLocalPlaylistScanPromptHandled(true)
                }
            }
        )
    }

    SettingsCardGroup {
        Column {
            SettingsFocusAnchor(active = highlightKey == "artist_separators") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_artist_separators) {
                ArrowPreference(
                    title = stringResource(R.string.settings_artist_separators),
                    summary = stringResource(R.string.settings_artist_separators_summary),
                    onClick = { activeSheet = ScanAdvancedSheet.SplitRules }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "album_merge_fields") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_album_merge_strategy) {
                ArrowPreference(
                    title = stringResource(R.string.settings_album_merge_strategy),
                    summary = stringResource(R.string.settings_album_merge_strategy_summary),
                    onClick = { activeSheet = ScanAdvancedSheet.AlbumMerge }
                )
                } // search-anchor:end

            }
            SettingsFocusAnchor(active = highlightKey == "search_all_categories" || highlightKey == "search_all_song_match_types") {
                // search-anchor:start
                SettingsSearchAnchor(R.string.settings_search_all_categories) {
                ArrowPreference(
                    title = stringResource(R.string.settings_search_all_categories),
                    summary = stringResource(R.string.settings_search_all_categories_summary),
                    onClick = { activeSheet = ScanAdvancedSheet.SearchScope }
                )
                } // search-anchor:end

            }
        }
    }

    NameSplitSettingsSheet(
        show = activeSheet == ScanAdvancedSheet.SplitRules,
        values = listOf(artistSeparators, artistProtectedNames, genreSeparators, genreProtectedNames),
        onDismissRequest = { activeSheet = null },
        onSave = { values -> scope.launch {
            settingsManager.setArtistSeparators(values[0])
            settingsManager.setArtistProtectedNames(values[1])
            settingsManager.setGenreSeparators(values[2])
            settingsManager.setGenreProtectedNames(values[3])
        } }
    )

    EllaMiuixBottomSheet(
        show = activeSheet == ScanAdvancedSheet.AlbumMerge,
        title = stringResource(R.string.settings_album_merge_strategy),
        onDismissRequest = { activeSheet = null }
    ) {
        SettingsCardGroup {
            Column {
                top.yukonga.miuix.kmp.basic.Text(
                    text = stringResource(R.string.custom_category_album_merge),
                    color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    modifier = androidx.compose.ui.Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
                )
                com.ella.music.data.CustomMetadataCategory.ALBUM_MERGE_FIELD_ORDER.forEach { field ->
                    val locked = field == com.ella.music.data.CustomMetadataCategory.MERGE_ALBUM
                    val enabled = locked || field in albumMergeFields.split(',')
                    SwitchPreference(
                        title = stringResource(albumMergeFieldLabel(field)),
                        checked = enabled,
                        enabled = !locked,
                        onCheckedChange = { checked ->
                            val current = albumMergeFields.split(',').filter { it.isNotBlank() }
                            val next = com.ella.music.data.CustomMetadataCategory.ALBUM_MERGE_FIELD_ORDER.filter {
                                it == com.ella.music.data.CustomMetadataCategory.MERGE_ALBUM ||
                                    (if (checked) it in current + field else it in current - field)
                            }
                            scope.launch { settingsManager.setAlbumMergeFields(next.joinToString(",")) }
                        }
                    )
                }
            }
        }
    }

    EllaMiuixBottomSheet(
        show = activeSheet == ScanAdvancedSheet.SearchScope,
        title = stringResource(R.string.settings_search_all_categories),
        onDismissRequest = { activeSheet = null }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
        ) {
            SettingsCardGroup {
                SettingsFocusAnchor(active = highlightKey == "search_all_categories") {
                    SearchAllCategoryTypesPreference(
                        enabledTypes = searchAllCategoryTypes,
                        onEnabledChange = { type, enabled ->
                            scope.launch { settingsManager.setSearchAllCategoryTypeEnabled(type, enabled) }
                        }
                    )
                }
            }
            SettingsCardGroup {
                SettingsFocusAnchor(active = highlightKey == "search_all_song_match_types") {
                    SearchAllSongMatchTypesPreference(
                        enabledTypes = searchAllSongMatchTypes,
                        onEnabledChange = { type, enabled ->
                            scope.launch { settingsManager.setSearchAllSongMatchTypeEnabled(type, enabled) }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchAllCategoryTypesPreference(
    enabledTypes: Set<String>,
    onEnabledChange: (String, Boolean) -> Unit
) {
    val options = listOf(
        "folder" to R.string.library_search_folders,
        "folder_playlist" to R.string.folder_playlist_title,
        "composer" to R.string.library_search_composers,
        "arranger" to R.string.library_search_arrangers,
        "lyricist" to R.string.library_search_lyricists,
        "producer" to R.string.library_search_producers,
        "genre" to R.string.library_search_genres,
        "year" to R.string.library_search_years
    )
    Column {
        top.yukonga.miuix.kmp.basic.Text(
            text = stringResource(R.string.settings_search_all_categories),
            color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurface,
            modifier = androidx.compose.ui.Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
        top.yukonga.miuix.kmp.basic.Text(
            text = stringResource(R.string.settings_search_all_categories_summary),
            color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp,
            modifier = androidx.compose.ui.Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
        )
        options.forEach { (type, labelRes) ->
            SwitchPreference(
                title = stringResource(labelRes),
                checked = type in enabledTypes,
                onCheckedChange = { onEnabledChange(type, it) }
            )
        }
    }
}

@Composable
private fun SearchAllSongMatchTypesPreference(
    enabledTypes: Set<String>,
    onEnabledChange: (String, Boolean) -> Unit
) {
    val options = listOf(
        "title" to R.string.library_search_match_title,
        "artist" to R.string.library_search_match_artist,
        "album" to R.string.library_search_match_album,
        "file_name" to R.string.library_search_match_file_name,
        "translated_name" to R.string.library_search_match_translated_name,
        "alias" to R.string.library_search_match_alias,
        "comment" to R.string.library_search_match_comment,
        "tag" to R.string.library_search_match_tag,
        "lyricist" to R.string.library_search_match_lyricist,
        "composer" to R.string.library_search_match_composer,
        "arranger" to R.string.library_search_match_arranger,
        "producer" to R.string.library_search_match_producer,
        "album_artist" to R.string.library_search_match_album_artist,
        "genre" to R.string.library_search_match_genre,
        "year" to R.string.library_search_match_year,
        "lyrics" to R.string.library_search_lyrics
    )
    Column {
        top.yukonga.miuix.kmp.basic.Text(
            text = stringResource(R.string.settings_search_all_song_match_types),
            color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurface,
            modifier = androidx.compose.ui.Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
        top.yukonga.miuix.kmp.basic.Text(
            text = stringResource(R.string.settings_search_all_song_match_types_summary),
            color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp,
            modifier = androidx.compose.ui.Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
        )
        options.forEach { (type, labelRes) ->
            SwitchPreference(
                title = stringResource(labelRes),
                checked = type in enabledTypes,
                onCheckedChange = { onEnabledChange(type, it) }
            )
        }
    }

}
