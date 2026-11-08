package com.ella.music.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.BiasAlignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import com.ella.music.R
import com.ella.music.data.SettingsManager
import com.ella.music.ui.effect.BgEffectBackground
import com.ella.music.ui.effect.WizardGlow
import com.ella.music.ui.components.ellaLayerBackdrop
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import com.ella.music.ui.about.aboutCardBlendColors
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRenderEffectSupported
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.basic.Icon
import com.ella.music.ui.components.GlassChevronBackwardIcon
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.preference.SwitchPreference
import com.ella.music.ui.components.EllaSpinnerPreference
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import androidx.compose.ui.state.ToggleableState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

@Composable
fun SettingsWizardScreen(
    onBack: () -> Unit,
    onOpenScanFolders: () -> Unit = {},
    onOpenCoverMedia: () -> Unit = {},
    onFinish: () -> Unit = onBack,
    mainViewModel: com.ella.music.viewmodel.MainViewModel? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    val lastStep = 4
    val playerPageStyle by settingsManager.playerPageStyle.collectCachedAsState(
        "wizardPlayerPageStyle",
        SettingsManager.DEFAULT_PLAYER_PAGE_STYLE
    )
    val playerImmersiveCover by settingsManager.playerImmersiveCover.collectCachedAsState("wizardPlayerImmersive", true)
    val playerBackgroundTheme by settingsManager.playerBackgroundTheme.collectCachedAsState(
        "wizardPlayerBgTheme",
        SettingsManager.PLAYER_BG_THEME_DARK
    )
    val playerBackgroundThemeLabels = listOf(
        stringResource(R.string.theme_follow_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark)
    )
    val playerShowSongAnnotation by settingsManager.playerShowSongAnnotation.collectCachedAsState(
        "wizardPlayerAnnotation",
        true
    )
    val filterVideoFiles by settingsManager.filterVideoFiles.collectCachedAsState("wizardFilterVideo", true)
    val librarySource by settingsManager.librarySource.collectCachedAsState("wizardLibrarySource", SettingsManager.LIBRARY_SOURCE_LOCAL)
    val coldStartAutoScan by settingsManager.coldStartAutoScan.collectCachedAsState(
        "wizardColdStartAutoScan",
        SettingsManager.DEFAULT_COLD_START_AUTO_SCAN
    )
    val bottomBarStyle by settingsManager.bottomBarStyle.collectCachedAsState("wizardBottomBarStyle", com.ella.music.data.BottomBarStyle.Floating)
    val appNowPlayingFlowBackground by settingsManager.appNowPlayingFlowBackground.collectCachedAsState(
        "wizardAppNowPlayingFlow",
        false
    )
    var showNeteaseAccount by remember { mutableStateOf(false) }
    // Wizard authorization toggles (page 2/5): first launch must not pop system
    // permission dialogs ahead of the wizard — MainActivity defers its requests
    // until the wizard is completed, and these rows own the grants instead.
    fun wizardMediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(android.Manifest.permission.READ_MEDIA_AUDIO)
        Build.VERSION.SDK_INT == Build.VERSION_CODES.Q -> arrayOf(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        )
        else -> arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    fun wizardMediaGranted(): Boolean = wizardMediaPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
    fun wizardNotifGranted(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    var wizardMediaGranted by remember { mutableStateOf(wizardMediaGranted()) }
    var wizardNotifGranted by remember { mutableStateOf(wizardNotifGranted()) }
    fun openAppDetailsSettings() {
        context.startActivity(Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ))
    }
    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { wizardMediaGranted = wizardMediaGranted() }
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        wizardNotifGranted = granted
        if (!granted) scope.launch { settingsManager.setNotificationPermissionPromptHandled(true) }
    }
    fun requestMediaAccess() {
        if (wizardMediaGranted) openAppDetailsSettings()
        else mediaPermissionLauncher.launch(wizardMediaPermissions())
    }
    fun requestNotificationAccess() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (wizardNotifGranted) openAppDetailsSettings()
        else notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    // Returning from a system dialog or the app-details screen re-reads grant state.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                wizardMediaGranted = wizardMediaGranted()
                wizardNotifGranted = wizardNotifGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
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
    )
    val bottomBarStyleOptions = listOf(
        com.ella.music.data.BottomBarStyle.Normal to stringResource(R.string.bottom_bar_style_normal),
        com.ella.music.data.BottomBarStyle.Floating to stringResource(R.string.bottom_bar_style_floating),
        com.ella.music.data.BottomBarStyle.LiquidGlass to stringResource(R.string.bottom_bar_style_liquid),
        com.ella.music.data.BottomBarStyle.FloatingPill to stringResource(R.string.bottom_bar_style_floating_pill)
    )
    val playerPageStyleOptions = listOf(
        SettingsManager.PLAYER_PAGE_STYLE_HALCYON to stringResource(R.string.settings_player_page_style_halcyon),
        SettingsManager.PLAYER_PAGE_STYLE_APPLE_MUSIC to stringResource(R.string.settings_player_page_style_apple_music),
        SettingsManager.PLAYER_PAGE_STYLE_IMMERSIVE_LYRICS to stringResource(R.string.settings_player_page_style_immersive_lyrics)
    )
    val selectedPlayerPageStyle = playerPageStyleOptions.indexOfFirst { it.first == playerPageStyle }
        .takeIf { it >= 0 } ?: 0
    val heroColor = MiuixTheme.colorScheme.onBackground
    val backdrop = rememberLayerBackdrop()
    // The wizard is not governed by the 流光効果 setting (bgEffectVersion) — that setting
    // only applies to the About page. The wizard always shows its own boot-wizard look.
    val blurEnable by remember { mutableStateOf(isRenderEffectSupported()) }
    val cardBlendColors = remember { aboutCardBlendColors(false) }
    val frosting = remember(backdrop, blurEnable, cardBlendColors) {
        if (blurEnable) SettingsCardFrosting(backdrop, blurEnable, cardBlendColors) else null
    }

    if (showNeteaseAccount) {
        com.ella.music.ui.online.NeteaseAccountScreen(onDismiss = { showNeteaseAccount = false }, mainViewModel = mainViewModel)
    }

    fun completeWizard() {
        scope.launch { settingsManager.setSetupWizardCompleted(true) }
        onFinish()
    }

    BackHandler(enabled = step > 0) {
        step -= 1
    }

    // The MIUI OOBE "流光" glow (com.android.provision's renderengine) as the page
    // background. The shader is dark-scene, so light theme renders it with the melox
    // wash (0.9 layer alpha + 15% white) over the light canvas. It is recorded into
    // `backdrop` so the frosted cards sample the aurora.
    val glowSupported = remember { isRuntimeShaderSupported() }
    var titleCenterY by remember { mutableStateOf<Float?>(null) }
    // The reveal ring plays once per wizard entry, like Provision's needAdmission path —
    // after it completes uShowCircle latches off for the session so the radial mask that
    // darkens beyond its edge can never replay across the bottom corners mid-transition.
    var ringPlayed by rememberSaveable { mutableStateOf(false) }
    // The page `backdrop` records at half resolution for scroll perf — too soft for the
    // next button's glass. The glow is one fullscreen quad, so it gets its own full-res
    // layer for the button to sample.
    val glowBackdrop = rememberLayerBackdrop()
    // Slide state lives above the background layer: Provision only puts the aurora
    // on the first and last OOBE pages — inner pages are plain — so the glow stays
    // mounted only while a glow page is on screen (including mid-slide).
    var displayedStep by remember { mutableIntStateOf(step) }
    var outgoingStep by remember { mutableIntStateOf(-1) }
    var slideForward by remember { mutableStateOf(true) }
    val slideProgress = remember { Animatable(1f) }
    LaunchedEffect(step) {
        if (step != displayedStep) {
            slideForward = step > displayedStep
            outgoingStep = displayedStep
            displayedStep = step
            slideProgress.snapTo(0f)
            slideProgress.animateTo(1f, tween(875, easing = OobeSpringEasing))
            outgoingStep = -1
        }
    }
    // Inner OOBE pages ride the light canvas; the two aurora pages are the
    // dark scene — the aurora's diffusion barely reads over a light canvas.
    val pageBg = Color(0xFFF4F4F7)
    val glowPageBg = Color.Black
    val glowStepVisible = displayedStep == 0 || displayedStep == lastStep ||
        outgoingStep == 0 || outgoingStep == lastStep
    // The scrollable page content is recorded so the bottom button bar can blur
    // whatever scrolls under it — inner pages' circle buttons sample it too.
    val contentBackdrop = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize().background(pageBg)) {
        if (glowStepVisible && glowSupported) {
            WizardGlow(
                modifier = Modifier.fillMaxSize()
                    .background(glowPageBg)
                    .ellaLayerBackdrop(backdrop)
                    .layerBackdrop(glowBackdrop),
                dark = true,
                showCircle = !ringPlayed,
                circleCenterY = { titleCenterY },
                maskBase = glowPageBg,
                onRingFinished = { ringPlayed = true },
            )
        } else if (glowStepVisible) {
            // Devices without RuntimeShader keep the flow background,
            // independent of bgEffectVersion.
            BgEffectBackground(
                dynamicBackground = true,
                modifier = Modifier.fillMaxSize(),
                bgModifier = Modifier.layerBackdrop(backdrop),
                effectBackground = true,
                isDarkTheme = true,
                isOs3 = true
            ) {}
        }
        // Provision treats the whole OOBE page as the sliding unit — actionbar,
        // title, content and the bottom button bar ride the transition together.
        val wizardPage: @Composable (Int) -> Unit = { stepPage ->
            val glowStep = stepPage == 0 || stepPage == lastStep
            val donePage = stepPage == lastStep
            // Inner pages are light-locked with dark text; the aurora pages
            // sit on the dark scene with white text (OS4 congratulation page
            // uses setTextColor(-1) — pure white — for the same reason).
            val pageOnBg = if (glowStep) Color.White else Color(0xDE000000)
            MiuixTheme(wizardLightColors, MiuixTheme.textStyles) {
            Box(Modifier.fillMaxSize()) {
                if (!glowStep) {
                    Box(
                        Modifier.fillMaxSize()
                            .background(pageBg)
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    // OOBE actionbar: skip only — back lives in the bottom button
                    // bar, and the congratulation page drops the bar entirely.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .height(48.dp)
                    ) {
                        if (!donePage) {
                            Text(
                                text = stringResource(R.string.settings_setup_wizard_skip),
                                color = pageOnBg.copy(alpha = 0.88f),
                                fontSize = 15.sp,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .clickable { completeWizard() }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                    // OOBE title block (new_provision_lyt_title): centered title and
                    // subtitle with 35dp side insets.
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 35.dp, end = 35.dp, bottom = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = stringResource(
                                if (donePage) R.string.settings_setup_wizard_welcome
                                else R.string.settings_setup_wizard
                            ),
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Bold,
                            color = pageOnBg,
                            modifier = Modifier.onGloballyPositioned { titleCenterY = it.boundsInRoot().center.y }
                        )
                        if (!donePage && stepPage > 0) {
                            Text(
                                text = stringResource(R.string.settings_setup_wizard_step, stepPage, lastStep - 1),
                                fontSize = 14.sp,
                                color = pageOnBg.copy(alpha = 0.72f),
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                    // Content + the floating button bar: the list runs to the
                    // screen's bottom edge so it can slide under the bar, which
                    // blurs it — like the OOBE pages' content under btn_layout.
                    // NOTE: the content backdrop layer must stay on the
                    // scrolling Column — the blur band / buttons inside this
                    // Box sample it, so recording the Box would let the layer
                    // capture its own consumers (render recursion → crash).
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (donePage) {
                            // Congratulation page: brand wordmark biased above
                            // center, like the OS4 congratulation logo.
                            Text(
                                text = stringResource(R.string.app_name),
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Bold,
                                color = pageOnBg,
                                modifier = Modifier.align(BiasAlignment(0f, -0.35f))
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clipToBounds()
                                    .verticalScroll(rememberSettingsScrollState("settings_wizard_$stepPage"))
                                    // Opaque page color inside the recorded
                                    // layer on inner pages — the blur band
                                    // needs an opaque texture to sample; glow
                                    // pages stay translucent for the aurora.
                                    .then(if (!glowStep) Modifier.background(pageBg) else Modifier)
                                    .ellaLayerBackdrop(contentBackdrop)
                                    .padding(horizontal = 20.dp)
                            ) {
                                // Frosted cards only make sense over the aurora —
                                // inner OOBE pages use the flat card look.
                                CompositionLocalProvider(
                                    LocalSettingsCardFrosting provides (if (glowStep) frosting else null)
                                ) {
            when (stepPage) {
                // Brand splash (Provision Startup): About-page hero + app name on
                // the aurora — the settings pages that follow count 1/3..3/3.
                0 -> {
                    Spacer(Modifier.weight(0.9f))
                    Text(
                        text = stringResource(R.string.app_name),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    Spacer(Modifier.weight(1.6f))
                }
                1 -> {
                    SmallTitle(text = stringResource(R.string.settings_setup_wizard_permissions))
                    SettingsCardGroup {
                        Column {
                            BasicComponent(
                                title = stringResource(R.string.settings_setup_wizard_permission_media),
                                summary = stringResource(R.string.settings_setup_wizard_permission_media_summary),
                                onClick = { requestMediaAccess() },
                                endActions = {
                                    Checkbox(
                                        state = ToggleableState(wizardMediaGranted),
                                        onClick = { requestMediaAccess() }
                                    )
                                }
                            )
                            BasicComponent(
                                title = stringResource(R.string.settings_setup_wizard_permission_notifications),
                                summary = stringResource(R.string.settings_setup_wizard_permission_notifications_summary),
                                onClick = { requestNotificationAccess() },
                                endActions = {
                                    Checkbox(
                                        state = ToggleableState(wizardNotifGranted),
                                        onClick = { requestNotificationAccess() }
                                    )
                                }
                            )
                        }
                    }
                    SmallTitle(text = stringResource(R.string.settings_library_scan))
                    SettingsCardGroup {
                        Column {
                            EllaSpinnerPreference(
                                title = stringResource(R.string.settings_library_source),
                                summary = stringResource(R.string.settings_library_source_summary),
                                items = librarySourceOptions.map { DropdownItem(title = it.second) },
                                selectedIndex = librarySourceOptions.indexOfFirst { it.first == librarySource }.coerceAtLeast(0),
                                onSelectedIndexChange = { index ->
                                    librarySourceOptions.getOrNull(index)?.first?.let { source ->
                                        if (source == SettingsManager.LIBRARY_SOURCE_NETEASE &&
                                            !com.ella.music.data.netease.NeteaseAccountStore.getInstance(context).account.value.loggedIn) {
                                            showNeteaseAccount = true
                                        }
                                        if (mainViewModel != null) mainViewModel.setLibrarySource(source)
                                        else scope.launch { settingsManager.setLibrarySource(source) }
                                    }
                                }
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_cold_start_auto_scan),
                                summary = stringResource(R.string.settings_cold_start_auto_scan_summary),
                                checked = coldStartAutoScan,
                                onCheckedChange = { scope.launch { settingsManager.setColdStartAutoScan(it) } }
                            )
                            top.yukonga.miuix.kmp.preference.ArrowPreference(
                                title = stringResource(R.string.settings_scan_folders),
                                summary = stringResource(R.string.settings_scan_folders_summary),
                                onClick = onOpenScanFolders
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_filter_video_files),
                                summary = stringResource(R.string.settings_filter_video_files_summary),
                                checked = filterVideoFiles,
                                onCheckedChange = { scope.launch { settingsManager.setFilterVideoFiles(it) } }
                            )
                        }
                    }
                }
                2 -> {
                    SmallTitle(text = stringResource(R.string.settings_player_page_style))
                    SettingsCardGroup {
                        Column {
                            EllaSpinnerPreference(
                                title = stringResource(R.string.settings_player_page_style),
                                summary = stringResource(R.string.settings_player_page_style_summary),
                                items = playerPageStyleOptions.map { DropdownItem(title = it.second) },
                                selectedIndex = selectedPlayerPageStyle,
                                onSelectedIndexChange = { index ->
                                    playerPageStyleOptions.getOrNull(index)?.first?.let { style ->
                                        scope.launch { settingsManager.setPlayerPageStyle(style) }
                                    }
                                }
                            )
                            EllaSpinnerPreference(
                                title = stringResource(R.string.settings_player_bg_theme),
                                summary = stringResource(R.string.settings_player_bg_theme_summary),
                                items = playerBackgroundThemeLabels.map { DropdownItem(title = it) },
                                selectedIndex = playerBackgroundTheme.coerceIn(playerBackgroundThemeLabels.indices),
                                onSelectedIndexChange = { index ->
                                    scope.launch { settingsManager.setPlayerBackgroundTheme(index) }
                                }
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_player_immersive_cover),
                                summary = stringResource(R.string.settings_player_immersive_cover_summary),
                                checked = playerImmersiveCover,
                                onCheckedChange = { scope.launch { settingsManager.setPlayerImmersiveCover(it) } }
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_player_show_song_annotation),
                                summary = stringResource(R.string.settings_player_show_song_annotation_summary),
                                checked = playerShowSongAnnotation,
                                onCheckedChange = { scope.launch { settingsManager.setPlayerShowSongAnnotation(it) } }
                            )
                        }
                    }
                    SmallTitle(text = stringResource(R.string.settings_wizard_interface))
                    SettingsCardGroup {
                        Column {
                            EllaSpinnerPreference(
                                title = stringResource(R.string.settings_bottom_bar_style),
                                summary = when (bottomBarStyle) {
                                    com.ella.music.data.BottomBarStyle.Normal -> stringResource(R.string.settings_bottom_bar_style_summary_normal)
                                    com.ella.music.data.BottomBarStyle.Floating -> stringResource(R.string.settings_bottom_bar_style_summary_floating)
                                    com.ella.music.data.BottomBarStyle.LiquidGlass -> stringResource(R.string.settings_bottom_bar_style_summary_liquid)
                                    com.ella.music.data.BottomBarStyle.FloatingPill -> stringResource(R.string.settings_bottom_bar_style_summary_floating_pill)
                                },
                                items = bottomBarStyleOptions.map { DropdownItem(title = it.second) },
                                selectedIndex = bottomBarStyleOptions.indexOfFirst { it.first == bottomBarStyle }.coerceAtLeast(0),
                                onSelectedIndexChange = { index ->
                                    bottomBarStyleOptions.getOrNull(index)?.first?.let { style ->
                                        scope.launch { settingsManager.setBottomBarStyle(style) }
                                    }
                                }
                            )
                            SwitchPreference(
                                title = stringResource(R.string.settings_app_now_playing_flow_background),
                                summary = stringResource(R.string.settings_wizard_flow_background_summary),
                                checked = appNowPlayingFlowBackground,
                                onCheckedChange = { scope.launch { settingsManager.setAppNowPlayingFlowBackground(it) } }
                            )
                        }
                    }
                }
                3 -> {
                    SettingsDynamicCoverSection()
                    SettingsMusicVideoSection()
                    SettingsArtistCoverSection()
                    SettingsCardGroup {
                        top.yukonga.miuix.kmp.preference.ArrowPreference(
                            title = stringResource(R.string.settings_cover_media),
                            summary = stringResource(R.string.settings_cover_media_summary),
                            onClick = onOpenCoverMedia
                        )
                    }
                }
                else -> Unit
            }
                                }
                                // Clearance so the last card can scroll clear of
                                // the floating button bar below.
                                Spacer(modifier = Modifier.height(116.dp))
                            }
                        }
                        // The buttons float over the content's bottom edge —
                        // content just scrolls underneath them, no blur band.
                        // OOBE btn_layout (new global style): circle icon buttons —
                        // back bottom-left, next bottom-right on inner pages; the
                        // welcome page centers its next button like OS3's startup
                        // page; the done page gets a wide "enter" pill.
                        val btnBackdrop = if (glowStep) glowBackdrop else contentBackdrop
                        // Only the welcome page's button gets the 1340ms delayed
                        // entry (AnimHelper.startPageBtnAnim, alpha+scale cubicOut
                        // 450ms); inner-page buttons ride the slide.
                        val nextEnter = remember(stepPage) { Animatable(if (stepPage == 0) 0f else 1f) }
                        LaunchedEffect(stepPage) {
                            if (stepPage == 0) {
                                nextEnter.animateTo(1f, tween(450, delayMillis = 1340, easing = EaseOutCubic))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(start = 24.dp, end = 24.dp, bottom = 28.dp)
                        ) {
                            if (donePage) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .fillMaxWidth()
                                        .height(56.dp)
                                        .glassPanel(
                                            backdrop = glowBackdrop,
                                            shape = GlassShape(28.dp),
                                            style = GlassDefaults.Style,
                                            material = GlassTopAppBarDefaults.buttonMaterial(),
                                            stroke = GlassEdgeStrokes.SmallDark,
                                            shadow = GlassShadows.Regular,
                                            shading = false,
                                            fallback = Modifier.clip(RoundedCornerShape(28.dp))
                                                .background(MiuixTheme.colorScheme.primary),
                                        )
                                        .clip(RoundedCornerShape(28.dp))
                                        .clickable { completeWizard() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_setup_wizard_enter),
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xDE000000)
                                    )
                                }
                            } else {
                                if (stepPage > 0) {
                                    OobeCircleButton(
                                        onClick = { step = stepPage - 1 },
                                        backdrop = btnBackdrop,
                                        isDark = glowStep,
                                        underlay = if (glowStep) null else Color.White,
                                        modifier = Modifier.align(Alignment.CenterStart)
                                    ) {
                                        Icon(
                                            imageVector = GlassChevronBackwardIcon,
                                            contentDescription = stringResource(R.string.common_back),
                                            tint = pageOnBg,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }
                                OobeCircleButton(
                                    onClick = { step = stepPage + 1 },
                                    backdrop = btnBackdrop,
                                    isDark = glowStep,
                                    underlay = if (glowStep) null else Color.White,
                                    modifier = Modifier
                                        .align(if (stepPage == 0) Alignment.Center else Alignment.CenterEnd)
                                        .graphicsLayer {
                                            alpha = nextEnter.value
                                            val s = 0.9f + 0.1f * nextEnter.value
                                            scaleX = s
                                            scaleY = s
                                        }
                                ) {
                                    Icon(
                                        imageVector = OobeNextArrowIcon,
                                        contentDescription = stringResource(R.string.settings_setup_wizard_next),
                                        tint = pageOnBg,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        // Provision moves between OOBE steps with the standard MIUI activity slide
        // (slide_in_right/slide_out_left, 875ms spring). Done with plain offset
        // placement rather than AnimatedContent: transition children get composited
        // into RenderNode layers, and the frosted cards sampling the glow backdrop
        // inside those layers flash black for a frame on Adreno/MIUI compositors.
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().clipToBounds()
        ) {
            val slideWidth = constraints.maxWidth
            if (outgoingStep >= 0) {
                Box(
                    Modifier.fillMaxSize().offset {
                        IntOffset(
                            ((if (slideForward) -1 else 1) * slideWidth * slideProgress.value).toInt(),
                            0
                        )
                    }
                ) { wizardPage(outgoingStep) }
            }
            Box(
                Modifier.fillMaxSize().offset {
                    IntOffset(
                        if (outgoingStep < 0) 0
                        else ((if (slideForward) 1 else -1) * slideWidth * (1f - slideProgress.value)).toInt(),
                        0
                    )
                }
            ) { wizardPage(displayedStep) }
        }
    }
}

// The OOBE circle icon button (new global style): a blurred disc over the page's
// own backdrop with an icon glyph inside.
@Composable
private fun OobeCircleButton(
    onClick: () -> Unit,
    backdrop: Backdrop,
    isDark: Boolean,
    underlay: Color? = null,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .size(58.dp)
            // Inner pages sit on a flat light canvas where the glass alone is
            // nearly invisible — a white disc underneath reads as floating.
            .then(if (underlay != null) Modifier.clip(CircleShape).background(underlay) else Modifier)
            .glassPanel(
                backdrop = backdrop,
                shape = GlassShape(29.dp),
                style = GlassDefaults.Style,
                material = GlassTopAppBarDefaults.buttonMaterial(),
                stroke = GlassTopAppBarDefaults.buttonStroke().takeIf { isDark },
                shadow = GlassShadows.Regular,
                shading = false,
                fallback = Modifier.clip(CircleShape).background(MiuixTheme.colorScheme.primary),
            )
            // The thin glass disc reads almost invisible on the light flat
            // pages — a faint dark rim keeps the floating buttons legible.
            .border(0.7.dp, Color(0x14000000), CircleShape)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content
    )
}

// The OOBE next arrow, vendored from com.android.provision's res/drawable/icon_arrow.xml.
private val OobeNextArrowIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "OobeNextArrow",
        defaultWidth = 30.5f.dp,
        defaultHeight = 22.44f.dp,
        viewportWidth = 30.51f,
        viewportHeight = 22.44f,
        autoMirror = true,
    ).addPath(
        pathData = addPathNodes(
            "M29.7773,11.9345C30.0173,11.6945 30.1371,11.3798 30.1366,11.0651" +
                "C30.1406,10.746 30.0209,10.4256 29.7774,10.182L20.9212,1.3259" +
                "C20.4421,0.8468 19.6652,0.8468 19.1861,1.3259C18.707,1.8051 18.707,2.5819" +
                " 19.1861,3.0611L25.7778,9.6528L1.6739,9.6527C0.9532,9.6527 0.3689,10.237" +
                " 0.3689,10.9577C0.3689,11.6785 0.9532,12.2627 1.6739,12.2627L25.9788,12.2627" +
                "L19.186,19.0555C18.7069,19.5346 18.7069,20.3115 19.186,20.7906" +
                "C19.6652,21.2698 20.442,21.2698 20.9212,20.7906L29.7773,11.9345Z"
        ),
        fill = SolidColor(Color.Black),
        pathFillType = PathFillType.NonZero,
    ).build()
}

// Provision's step transition is an 875ms translate through androidx's
// springInterpolator (springDamping=1, springResponse=0.55). Critical damping:
// x(t) = 1 - (1 + wt)e^-wt with w = 2PI/response, t in seconds.
private val OobeSpringEasing = Easing { fraction ->
    val w = (2.0 * Math.PI / 0.55).toFloat()
    val t = fraction * 0.875f
    1f - (1f + w * t) * kotlin.math.exp(-w * t)
}

// Light-locked like the OOBE: inner pages are the light canvas, the welcome
// page rides the light aurora; only the congratulation page goes dark.
private val wizardLightColors = lightColorScheme()
