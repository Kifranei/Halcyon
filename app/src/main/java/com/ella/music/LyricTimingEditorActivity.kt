package com.ella.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.MatchCandidateEditBridge
import com.ella.music.ui.components.LyricTimingEditorLauncher
import com.ella.music.ui.theme.EllaTheme
import com.ella.music.ui.theme.MONET_COVER
import com.ella.music.ui.theme.THEME_DARK
import com.ella.music.ui.theme.THEME_FOLLOW_SYSTEM
import com.ella.music.viewmodel.LyricTimingEditorViewModel
import com.ella.music.viewmodel.MainViewModel
import com.ella.music.viewmodel.PlayerViewModel
import top.yukonga.miuix.kmp.basic.Scaffold

class LyricTimingEditorActivity : ComponentActivity() {
    private val mainViewModel: MainViewModel by viewModels()
    private val playerViewModel: PlayerViewModel by viewModels()
    private val editorViewModel: LyricTimingEditorViewModel by viewModels()

    private var activeMatchEditToken: String? = null
    private var editorContentMounted = false
    private var hasResetPlaybackSpeedOnExit = false

    private fun resetPlaybackSpeedIfNeeded() {
        if (!editorContentMounted || hasResetPlaybackSpeedOnExit) return
        hasResetPlaybackSpeedOnExit = true
        playerViewModel.setPlaybackSpeed(1.0f)
    }

    private fun exitEditor() {
        resetPlaybackSpeedIfNeeded()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val sourceIntent = intent
        val matchEditToken = LyricTimingEditorLauncher.matchEditTokenFrom(sourceIntent)
        val matchEditRequest = if (matchEditToken != null) {
            activeMatchEditToken = matchEditToken
            val req = MatchCandidateEditBridge.getRequest(matchEditToken)
            if (req == null) {
                // Process was recreated in background and in-memory match session is gone.
                // Safely finish without falling back to reading local song lyrics.
                finish()
                return
            }
            req
        } else {
            null
        }

        val preferEmbeddedLyrics = if (matchEditRequest != null) {
            false
        } else {
            LyricTimingEditorLauncher.isExternalLaunch(sourceIntent)
        }
        val preferTtmlOverride = if (matchEditRequest != null) {
            null
        } else {
            LyricTimingEditorLauncher.preferTtmlOverrideFrom(sourceIntent)
        }
        val song = matchEditRequest?.song ?: LyricTimingEditorLauncher.songFrom(this, sourceIntent)
        if (song == null) {
            finish()
            return
        }
        editorContentMounted = true
        setContent {
            val settings = remember { SettingsManager.getInstance(this) }
            val themeMode by settings.themeMode.collectAsState(initial = THEME_FOLLOW_SYSTEM)
            val monetMode by settings.monetColorMode.collectAsState(initial = 0)
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val isDark = if (themeMode == THEME_DARK) true else if (themeMode == THEME_FOLLOW_SYSTEM) systemDark else false
            LaunchedEffect(isDark) {
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !isDark
                WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !isDark
            }
            EllaTheme(
                themeMode = themeMode,
                monetMode = if (monetMode == MONET_COVER) 0 else monetMode,
                systemDarkOverride = systemDark
            ) {
                // Miuix Scaffold provides the overlay/popup host required by EllaMiuixDialog and
                // ConfirmDangerDialog (fixes B6 in standalone LyricTimingEditorActivity).
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color.Transparent,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { _ ->
                    val resolveReadTarget = remember(song.path, preferEmbeddedLyrics, sourceIntent) {
                        suspend {
                            runCatching {
                                LyricTimingEditorLauncher.lyricsReadTargetFromExternal(
                                    applicationContext,
                                    sourceIntent,
                                    song
                                )
                            }.getOrDefault(
                                com.ella.music.ui.components.ExternalLyricsReadTarget(
                                    song = song,
                                    copiedToCache = false
                                )
                            )
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                        LyricTimingEditorScreen(
                            song = song,
                            resolveReadTarget = resolveReadTarget,
                            preferEmbeddedLyrics = preferEmbeddedLyrics,
                            preferTtmlOverride = preferTtmlOverride,
                            matchEditRequest = matchEditRequest,
                            mainViewModel = mainViewModel,
                            playerViewModel = playerViewModel,
                            editorViewModel = editorViewModel,
                            onBack = ::exitEditor
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            resetPlaybackSpeedIfNeeded()
            activeMatchEditToken?.let(MatchCandidateEditBridge::removeRequest)
        }
        super.onDestroy()
    }
}
