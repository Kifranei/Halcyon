package com.ella.music.player

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import com.ella.music.data.lyrics.display.ExternalLyricLine
import com.ella.music.data.lyrics.display.ExternalVocalTrack
import com.ella.music.data.lyrics.display.toExternalLyricLine
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.Song
import com.hchen.superlyricapi.SuperLyricData
import com.hchen.superlyricapi.SuperLyricHelper
import com.hchen.superlyricapi.SuperLyricLine
import com.hchen.superlyricapi.SuperLyricWord

class SuperLyricBridge {
    private var enabled = false
    private var registered = false
    private var secondaryMode = SecondaryMode.Translation
    private var lastKey: SuperLyricDedupKey? = null
    private var lastSongKey: String? = null
    private var lastSong: Song? = null
    private var consecutiveFailures = 0
    private var retryAfterElapsedMs = 0L

    fun setEnabled(enabled: Boolean) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        lastKey = null
        lastSongKey = null
        resetRetryState()
        if (enabled) {
            register()
        } else {
            sendStop()
            unregister()
        }
    }

    fun isEnabled(): Boolean = enabled

    fun setSecondaryMode(mode: SecondaryMode) {
        if (secondaryMode == mode) return
        secondaryMode = mode
        lastKey = null
    }

    fun sendSong(song: Song) {
        if (!enabled) return
        val songKey = song.superLyricSongKey()
        if (songKey == lastSongKey) return
        lastSongKey = songKey
        lastKey = null
        lastSong = song
        register()
    }

    fun sendLyric(line: LyricLine?, positionMs: Long, showTranslation: Boolean, force: Boolean = false) {
        if (!enabled || line == null) return
        val projected = line.toExternalLyricLine(fallbackDurationMs = 3_000L) ?: return
        val song = lastSong
        val key = buildDedupKey(song, projected, showTranslation)
        if (!force && key == lastKey) return
        if (!register()) return
        runCatching {
            SuperLyricHelper.sendLyric(buildData(song, projected, positionMs, showTranslation))
            lastKey = key
            resetRetryState()
        }.onFailure {
            recordFailure("send", it)
        }
    }

    fun sendStop() {
        if (!registered) return
        runCatching {
            SuperLyricHelper.sendStop(
                SuperLyricData()
                    .setTitle(lastSong?.title)
                    .setArtist(lastSong?.artist)
                    .setAlbum(lastSong?.album)
            )
        }
        lastKey = null
    }

    fun destroy() {
        sendStop()
        unregister()
        lastSong = null
        lastKey = null
        lastSongKey = null
        resetRetryState()
    }

    private fun Song.superLyricSongKey(): String =
        listOf(id, title, artist, album, duration, path).joinToString("|")

    private fun ExternalLyricLine.secondaryTextForSuperLyric(showTranslation: Boolean): String? {
        return when (secondaryMode) {
            SecondaryMode.Off -> null
            SecondaryMode.Translation -> if (showTranslation) primary.translation else null
            SecondaryMode.Pronunciation -> primary.pronunciation
        }
    }

    internal data class SuperLyricDedupKey(
        val songId: Long?,
        val projected: ExternalLyricLine,
        val secondaryMode: SecondaryMode,
        val showTranslation: Boolean,
        val secondaryText: String?
    )

    internal fun dedupKeyFor(
        song: Song?,
        line: LyricLine,
        showTranslation: Boolean
    ): SuperLyricDedupKey? {
        val projected = line.toExternalLyricLine(fallbackDurationMs = 3_000L) ?: return null
        return buildDedupKey(song, projected, showTranslation)
    }

    private fun buildDedupKey(
        song: Song?,
        projected: ExternalLyricLine,
        showTranslation: Boolean
    ): SuperLyricDedupKey = SuperLyricDedupKey(
        songId = song?.id,
        projected = projected,
        secondaryMode = secondaryMode,
        showTranslation = showTranslation,
        secondaryText = projected.secondaryTextForSuperLyric(showTranslation)
    )

    internal fun dataForLine(
        song: Song?,
        line: LyricLine,
        positionMs: Long,
        showTranslation: Boolean
    ): SuperLyricData {
        val projected = line.toExternalLyricLine(fallbackDurationMs = 3_000L)
            ?: ExternalLyricLine(
                primary = ExternalVocalTrack(
                    text = "",
                    words = emptyList(),
                    startMs = line.timeMs,
                    endMs = line.endMs ?: (line.timeMs + 3_000L),
                    translation = null,
                    pronunciation = null,
                    pronunciationWords = emptyList()
                ),
                secondary = null,
                agent = line.agent,
                isTtml = line.isTtml,
                isOpeningMetadata = line.isOpeningMetadata
            )
        return buildData(song, projected, positionMs, showTranslation)
    }

    private fun buildData(
        song: Song?,
        projected: ExternalLyricLine,
        positionMs: Long,
        showTranslation: Boolean
    ): SuperLyricData {
        val primary = projected.primary
        val secondaryTrack = projected.secondary
        val secondaryText = projected.secondaryTextForSuperLyric(showTranslation)
        val pronunciation = primary.pronunciation
            ?.takeIf { secondaryMode == SecondaryMode.Pronunciation }
        return SuperLyricData()
            .setTitle(song?.title)
            .setArtist(song?.artist)
            .setAlbum(song?.album)
            // API 3.6 receivers can resume/seek inside the current line using the real clock.
            .setDuration(song?.duration?.coerceAtLeast(0L) ?: 0L)
            .setPosition(positionMs.coerceAtLeast(0L))
            .setLyric(
                SuperLyricLine(
                    primary.text,
                    primary.toSuperWords(),
                    primary.startMs,
                    primary.endMs
                )
            )
            .setSecondary(
                secondaryTrack?.let { sec ->
                    SuperLyricLine(sec.text, sec.toSuperWords(), sec.startMs, sec.endMs)
                }
            )
            .setTranslation(
                secondaryText?.let {
                    SuperLyricLine(it, primary.startMs, primary.endMs)
                }
            )
            .setExtra(pronunciation?.let {
                Bundle().apply {
                    putString("pronunciation", it)
                    putString("phonetic", it)
                }
            })
    }

    enum class SecondaryMode {
        Off,
        Translation,
        Pronunciation
    }

    private fun register(): Boolean {
        if (!enabled) return false
        if (registered) return true
        if (SystemClock.elapsedRealtime() < retryAfterElapsedMs) return false

        val available = runCatching { SuperLyricHelper.isAvailable() }
            .getOrElse {
                recordFailure("availability check", it)
                return false
            }
        if (!available) {
            recordFailure("attach")
            return false
        }

        return runCatching {
            SuperLyricHelper.registerPublisher()
            SuperLyricHelper.setSystemPlayStateListenerEnabled(true)
            registered = true
            true
        }.getOrElse {
            recordFailure("register", it)
            false
        }
    }

    private fun unregister() {
        if (!registered) return
        runCatching { SuperLyricHelper.unregisterPublisher() }
        registered = false
    }

    private fun recordFailure(operation: String, cause: Throwable? = null) {
        registered = false
        consecutiveFailures++
        val delayMs = superLyricRetryDelayMs(consecutiveFailures)
        retryAfterElapsedMs = SystemClock.elapsedRealtime() + delayMs
        val reason = cause?.let { " (${it.javaClass.simpleName}: ${it.message.orEmpty()})" }.orEmpty()
        Log.w(TAG, "SuperLyric $operation unavailable; retry in ${delayMs / 1000}s$reason")
    }

    private fun resetRetryState() {
        consecutiveFailures = 0
        retryAfterElapsedMs = 0L
    }

    private fun ExternalVocalTrack.toSuperWords(): Array<SuperLyricWord>? {
        if (words.isEmpty()) return null
        return wordsWithLineSpacing()
            .map { SuperLyricWord(it.text, it.startMs, it.endMs) }
            .toTypedArray()
    }

    private companion object {
        const val TAG = "SuperLyricBridge"
    }
}

internal fun superLyricRetryDelayMs(failureCount: Int): Long {
    val exponent = (failureCount.coerceAtLeast(1) - 1).coerceAtMost(4)
    return (SUPER_LYRIC_INITIAL_RETRY_MS * (1L shl exponent))
        .coerceAtMost(SUPER_LYRIC_MAX_RETRY_MS)
}

private const val SUPER_LYRIC_INITIAL_RETRY_MS = 30_000L
private const val SUPER_LYRIC_MAX_RETRY_MS = 5 * 60_000L
