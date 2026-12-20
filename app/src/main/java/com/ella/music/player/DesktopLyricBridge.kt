package com.ella.music.player

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log

/** Window operations only. Content and media time are shared in process by version. */
class DesktopLyricBridge(private val context: Context) {
    private var enabled = false
    private var hostPage = DesktopLyricService.HOST_PAGE_NONE

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        if (enabled) {
            DesktopLyricService.resetUserHidden()
            if (!canDrawOverlay()) {
                Log.w("DesktopLyricBridge", "Cannot enable desktop lyrics: overlay permission is missing")
                return
            }
            context.startService(Intent(context, DesktopLyricService::class.java).setAction(DesktopLyricService.ACTION_ENABLE))
            sendHostPage()
        } else {
            context.startService(Intent(context, DesktopLyricService::class.java).setAction(DesktopLyricService.ACTION_HIDE))
        }
    }

    fun unlock() {
        if (!canDrawOverlay() || DesktopLyricService.userHidden) return
        context.startService(Intent(context, DesktopLyricService::class.java).setAction(DesktopLyricService.ACTION_UNLOCK))
    }

    fun isEnabled(): Boolean = enabled

    fun setHostPage(page: Int) {
        if (hostPage == page) return
        hostPage = page
        if (enabled) sendHostPage()
    }

    internal fun updatePresentation(translation: Boolean, pronunciation: Boolean, ruby: Boolean) {
        DesktopLyricPresentation.value.value = Triple(translation, pronunciation, ruby)
    }

    /** Empty/new-song content is already published by the owner; keep the window subscription. */
    fun clearLyric() = Unit

    fun applySettings() {
        if (!enabled || !canDrawOverlay() || DesktopLyricService.userHidden) return
        context.startService(Intent(context, DesktopLyricService::class.java).setAction(DesktopLyricService.ACTION_APPLY_SETTINGS))
    }

    private fun canDrawOverlay(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    private fun sendHostPage() {
        if (!enabled || !canDrawOverlay() || DesktopLyricService.userHidden) return
        context.startService(Intent(context, DesktopLyricService::class.java)
            .setAction(DesktopLyricService.ACTION_SET_HOST_PAGE).putExtra(DesktopLyricService.EXTRA_HOST_PAGE, hostPage))
    }
}

internal object DesktopLyricPresentation {
    val value = kotlinx.coroutines.flow.MutableStateFlow(Triple(true, true, true))
}
