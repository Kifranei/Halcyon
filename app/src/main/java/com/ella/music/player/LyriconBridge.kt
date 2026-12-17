package com.ella.music.player

import android.content.Context
import android.util.Log
import com.ella.music.R
import com.ella.music.data.lyrics.display.toExternalLyricLine
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.provider.ProviderLogo
import io.github.proify.lyricon.provider.service.addConnectionListener

class LyriconBridge(private val context: Context) {

    companion object {
        private const val TAG = "LyriconBridge"
    }

    private var provider: LyriconProvider? = null
    private var enabled = false
    private var secondaryMode = SecondaryMode.Translation

    private var lastSongId: String? = null
    private var lastSong: Song? = null
    private var lastLyrics: List<LyricLine> = emptyList()
    private var lastSentSignature: String? = null

    fun initialize() {
        if (provider != null) return
        try {
            provider = LyriconFactory.createProvider(
                context = context,
                logo = ProviderLogo
                    .fromDrawable(context, R.drawable.ic_flyme_ticker, width = 96, height = 96)
                    .copy(colorful = false)
            )
            provider?.service?.addConnectionListener {
                onConnected {
                    Log.i(TAG, "Lyricon connected")
                    resendLastSong()
                }
                onReconnected {
                    Log.i(TAG, "Lyricon reconnected")
                    resendLastSong()
                }
                onDisconnected { Log.w(TAG, "Lyricon disconnected") }
                onConnectTimeout { Log.w(TAG, "Lyricon connection timeout") }
            }
            provider?.register()
            Log.i(TAG, "Lyricon provider registered")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Lyricon", e)
            provider = null
        }
    }

    fun destroy() {
        provider?.destroy()
        provider = null
        lastSongId = null
        lastSong = null
        lastLyrics = emptyList()
        lastSentSignature = null
    }

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        if (enabled) {
            initialize()
        } else {
            provider?.unregister()
            provider?.destroy()
            provider = null
            lastSongId = null
            lastSong = null
            lastLyrics = emptyList()
            lastSentSignature = null
        }
    }

    fun isEnabled() = enabled

    fun setSecondaryMode(mode: SecondaryMode) {
        if (secondaryMode == mode) return
        secondaryMode = mode
        provider?.player?.setDisplayTranslation(mode.displayTranslation)
        resendLastSong()
    }

    fun sendSong(song: Song, lyrics: List<LyricLine>, force: Boolean = false) {
        if (!enabled) return
        val p = provider ?: return

        lastSongId = song.id.toString()
        lastSong = song
        lastLyrics = lyrics
        val signature = song.lyriconSignature(lyrics)
        if (!force && signature == lastSentSignature) {
            p.player.setDisplayTranslation(secondaryMode.displayTranslation)
            return
        }

        try {
            val richLyrics = buildLyriconRichLines(lyrics, secondaryMode)

            val lyriconSong = io.github.proify.lyricon.lyric.model.Song(
                id = song.id.toString(),
                name = song.title,
                artist = song.artist,
                duration = song.duration,
                lyrics = richLyrics
            )

            p.player.setSong(lyriconSong)
            p.player.setDisplayTranslation(secondaryMode.displayTranslation)
            lastSentSignature = signature
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send song to Lyricon", e)
        }
    }

    fun sendPlaybackState(playing: Boolean) {
        if (!enabled) return
        try {
            provider?.player?.setPlaybackState(playing)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send playback state", e)
        }
    }

    fun sendPosition(positionMs: Long) {
        if (!enabled) return
        try {
            provider?.player?.setPosition(positionMs)
        } catch (e: Exception) {
            // Silently ignore position update errors
        }
    }

    fun seekTo(positionMs: Long) {
        if (!enabled) return
        try {
            provider?.player?.seekTo(positionMs)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to seek", e)
        }
    }

    fun clearSong() {
        if (!enabled) return
        lastSongId = null
        lastSong = null
        lastLyrics = emptyList()
        lastSentSignature = null
        try {
            provider?.player?.setSong(null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear song", e)
        }
    }

    private fun resendLastSong() {
        val song = lastSong ?: return
        sendSong(song, lastLyrics, force = true)
    }

    private fun Song.lyriconSignature(lyrics: List<LyricLine>): String =
        buildLyriconSignature(this, lyrics, secondaryMode)

    enum class SecondaryMode(val displayTranslation: Boolean) {
        Off(false),
        Translation(true),
        Pronunciation(true)
    }
}

internal fun buildLyriconSignature(
    song: Song,
    lyrics: List<LyricLine>,
    secondaryMode: LyriconBridge.SecondaryMode
): String {
    val projectedLines = lyrics.mapIndexedNotNull { index, rawLine ->
        rawLine.toExternalLyricLine(
            nextLine = lyrics.getOrNull(index + 1),
            fallbackDurationMs = 3_000L
        )
    }
    var lyricHash = 17
    projectedLines.forEach { line ->
        lyricHash = 31 * lyricHash + line.hashCode()
    }
    return listOf(
        song.id,
        song.title,
        song.artist,
        song.duration,
        song.path,
        projectedLines.size,
        lyricHash,
        secondaryMode
    ).joinToString("|")
}

internal fun buildLyriconRichLines(
    lyrics: List<LyricLine>,
    secondaryMode: LyriconBridge.SecondaryMode
): List<RichLyricLine> {
    return lyrics.mapIndexedNotNull { index, rawLine ->
        val projected = rawLine.toExternalLyricLine(
            nextLine = lyrics.getOrNull(index + 1),
            fallbackDurationMs = 3_000L
        ) ?: return@mapIndexedNotNull null
        val primary = projected.primary
        val words = primary.wordsWithLineSpacing().map { word ->
            LyricWord(
                text = word.text,
                begin = word.startMs,
                end = word.endMs
            )
        }
        val secondaryTrack = projected.secondary
        val secondaryWords = secondaryTrack?.wordsWithLineSpacing()?.map { word ->
            LyricWord(
                text = word.text,
                begin = word.startMs,
                end = word.endMs
            )
        }.orEmpty()

        val translation = when (secondaryMode) {
            LyriconBridge.SecondaryMode.Off -> null
            LyriconBridge.SecondaryMode.Translation -> primary.translation
            LyriconBridge.SecondaryMode.Pronunciation -> primary.pronunciation
        }
        val roma = when (secondaryMode) {
            LyriconBridge.SecondaryMode.Pronunciation -> primary.pronunciation
            else -> null
        }

        val lineEnd = maxOf(primary.endMs, secondaryTrack?.endMs ?: primary.endMs)

        RichLyricLine(
            begin = primary.startMs,
            end = lineEnd,
            isAlignedRight = projected.agent.equals("v2", ignoreCase = true),
            text = primary.text,
            words = words.ifEmpty { null },
            secondary = secondaryTrack?.text,
            secondaryWords = secondaryWords.ifEmpty { null },
            translation = translation,
            roma = roma
        )
    }
}
