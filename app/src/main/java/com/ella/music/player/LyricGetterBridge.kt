package com.ella.music.player

import android.content.Context
import android.util.Log
import cn.lyric.getter.api.API
import cn.lyric.getter.api.data.ExtraData
import com.ella.music.data.lyrics.display.toExternalVocalTrack
import com.ella.music.data.model.LyricLine

class LyricGetterBridge(context: Context) {
    private val api = API()
    private val packageName = context.packageName
    private var enabled = false
    private var lastPayload: String? = null

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        lastPayload = null
        if (!enabled) clearLyric()
    }

    fun isEnabled(): Boolean = enabled

    fun sendLyric(line: LyricLine?, force: Boolean = false) {
        if (!enabled) return
        val track = line?.toExternalVocalTrack() ?: return
        val text = track.text.trim().takeIf { it.isNotBlank() && !it.isMusicSymbolOnly() } ?: return
        val payload = "${track.startMs}:$text"
        if (!force && payload == lastPayload) return
        lastPayload = payload

        val hasExplicitTiming = if (line.text.isBlank()) {
            line.backgroundEndMs != null ||
                line.backgroundVocal?.endMs != null ||
                line.endMs != null ||
                track.words.isNotEmpty()
        } else {
            line.endMs != null || track.words.isNotEmpty()
        }
        val delayMs = if (hasExplicitTiming) {
            track.durationMs.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        } else {
            0
        }

        runCatching {
            api.sendLyric(
                text,
                ExtraData().apply {
                    this.packageName = this@LyricGetterBridge.packageName
                    base64Icon = ""
                    useOwnMusicController = false
                    delay = delayMs
                }
            )
        }.onFailure {
            Log.w(TAG, "Failed to send Lyric Getter lyric", it)
            lastPayload = null
        }
    }

    fun clearLyric() {
        lastPayload = null
        runCatching { api.clearLyric() }
            .onFailure { Log.w(TAG, "Failed to clear Lyric Getter lyric", it) }
    }

    private fun String.isMusicSymbolOnly(): Boolean =
        all { char ->
            char.isWhitespace() ||
                char in setOf('♪', '♫', '♬', '♩', '♭', '♯', '♮') ||
                Character.UnicodeBlock.of(char) == Character.UnicodeBlock.MUSICAL_SYMBOLS
        }

    private companion object {
        const val TAG = "LyricGetterBridge"
    }
}
