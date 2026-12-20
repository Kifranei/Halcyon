package com.ella.music.player

import com.ella.music.data.lyrics.display.PreparedPlaybackLyrics
import com.ella.music.data.lyrics.timeline.LyricTimelines
import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricBackgroundVocal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class VersionedPlaybackLyrics(
    val instance: Long = 0,
    val version: Long = 0,
    val songKey: String? = null,
    val prepared: PreparedPlaybackLyrics = PreparedPlaybackLyrics.EMPTY
) {
    val timeline = LyricTimelines.get(prepared.lines)
    fun desktopLine(index: Int, showTranslation: Boolean, showPronunciation: Boolean): LyricLine? {
        val line = prepared.lines.getOrNull(index) ?: return null
        val companions = prepared.lines.filter { it.origin?.groupId == line.origin?.groupId && it.origin?.background == true }
        val background = companions.singleOrNull()?.takeIf { line.origin?.background == false }
        return line.copy(
            translation = line.translation.takeIf { showTranslation }, pronunciation = line.pronunciation.takeIf { showPronunciation },
            pronunciationWords = line.pronunciationWords.takeIf { showPronunciation }.orEmpty(),
            backgroundText = background?.backgroundText ?: line.backgroundText,
            backgroundWords = background?.backgroundWords ?: line.backgroundWords,
            backgroundStartMs = background?.timeMs ?: line.backgroundStartMs,
            backgroundEndMs = background?.endMs ?: line.backgroundEndMs,
            backgroundBeforePrimary = background?.timeMs?.let { it < line.timeMs } ?: line.backgroundBeforePrimary,
            backgroundTranslation = (background?.translation ?: line.backgroundTranslation).takeIf { showTranslation },
            backgroundVocal = background?.let { LyricBackgroundVocal(it.backgroundText.orEmpty(), it.backgroundWords,
                it.rubySegments, it.hasExplicitRuby, it.pronunciation.takeIf { showPronunciation },
                it.pronunciationWords.takeIf { showPronunciation }.orEmpty(), it.translation.takeIf { showTranslation },
                it.timeMs, it.endMs, it.vocalId) } ?: line.backgroundVocal
        )
    }
}

/** Same-process, versioned content. Window intents carry operations, never syllable serialization. */
internal object PlaybackLyricStore {
    private val mutable = MutableStateFlow(VersionedPlaybackLyrics())
    val state = mutable.asStateFlow()
    fun begin(instance: Long, songKey: String?): Long {
        val old = mutable.value
        if (old.instance == instance && old.songKey == songKey) return old.version
        val version = old.version + 1
        mutable.value = VersionedPlaybackLyrics(instance, version, songKey)
        return version
    }
    fun publish(instance: Long, songKey: String, prepared: PreparedPlaybackLyrics, expectedVersion: Long? = null): Boolean {
        val old = mutable.value
        if (old.instance != instance || old.songKey != songKey || expectedVersion != null && old.version != expectedVersion) return false
        mutable.value = old.copy(version = old.version + 1, prepared = prepared)
        return true
    }
}
