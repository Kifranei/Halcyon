package com.ella.music.player

import com.ella.music.data.lyrics.display.PreparedPlaybackLyrics
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.model.GroupBackgroundMode
import com.ella.music.data.model.LyricLine
import com.ella.music.data.repository.MusicRepository
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal data class LyricSelectionState(
    val formatOverrides: Map<String, Boolean?> = emptyMap(),
    val pendingSourceMode: Int? = null
)

internal sealed interface LyricPreparationIntent {
    data class SelectFormatOverride(val songKey: String, val preferTtml: Boolean?) : LyricPreparationIntent
    data class ApplySourceMode(val mode: Int, val clearOverrideSongKey: String?) : LyricPreparationIntent
    data class ForceReload(val songKey: String) : LyricPreparationIntent
}

internal data class PublishedPlaybackLyrics(
    val instance: Long = 0L,
    val version: Long = 0L,
    val songKey: String? = null,
    val loaded: LoadedLyrics? = null,
    val prepared: PreparedPlaybackLyrics = PreparedPlaybackLyrics.EMPTY,
    val formatAvailability: MusicRepository.LyricFormatAvailability = MusicRepository.LyricFormatAvailability(),
    val preferTtml: Boolean? = null,
    val loading: Boolean = false
) {
    val timeline = prepared.timeline

    fun desktopPair(
        index: Int,
        showTranslation: Boolean,
        showPronunciation: Boolean
    ): Pair<LyricLine, LyricLine?>? {
        val line = prepared.lines.getOrNull(index) ?: return null
        val filteredLine = line.copy(
            translationTrack = line.translationTrack.takeIf { showTranslation },
            pronunciationTrack = line.pronunciationTrack.takeIf { showPronunciation }
        )
        val companion = if (!line.isBackground) {
            val group = prepared.groups.firstOrNull {
                it.primaryIndex == index && it.backgroundMode == GroupBackgroundMode.EXPANDABLE_SINGLE
            }
            group?.backgroundIndices?.singleOrNull()?.let { bgIndex ->
                prepared.lines.getOrNull(bgIndex)?.let { bg ->
                    bg.copy(
                        translationTrack = bg.translationTrack.takeIf { showTranslation },
                        pronunciationTrack = bg.pronunciationTrack.takeIf { showPronunciation }
                    )
                }
            }
        } else {
            null
        }
        return filteredLine to companion
    }
}

/** Compatibility alias for tests or callers referencing the earlier store snapshot name. */
internal typealias VersionedPlaybackLyrics = PublishedPlaybackLyrics

/** Owned by [PlaybackService]: sole loader and publisher of active-song playback lyrics. */
internal interface PlaybackLyricCoordinator {
    val state: StateFlow<PublishedPlaybackLyrics>
    fun submit(intent: LyricPreparationIntent)
}

/** Same-process, versioned content. Window intents carry operations, never syllable serialization. */
internal object PlaybackLyricStore : PlaybackLyricCoordinator {
    private val mutable = MutableStateFlow(PublishedPlaybackLyrics())
    private val mutableSelection = MutableStateFlow(LyricSelectionState())
    private val mutableFormatOverrides = MutableStateFlow<Map<String, Boolean?>>(emptyMap())
    private val reloadSequence = AtomicLong(0L)
    private val mutableReloadTrigger = MutableStateFlow<Pair<String?, Long>>(null to 0L)

    override val state: StateFlow<PublishedPlaybackLyrics> = mutable.asStateFlow()
    val selection: StateFlow<LyricSelectionState> = mutableSelection.asStateFlow()
    val formatOverrides: StateFlow<Map<String, Boolean?>> = mutableFormatOverrides.asStateFlow()
    val reloadTrigger: StateFlow<Pair<String?, Long>> = mutableReloadTrigger.asStateFlow()

    private inline fun updateSelection(transform: (LyricSelectionState) -> LyricSelectionState) {
        synchronized(this) {
            val updated = transform(mutableSelection.value)
            mutableSelection.value = updated
            if (mutableFormatOverrides.value !== updated.formatOverrides) {
                mutableFormatOverrides.value = updated.formatOverrides
            }
        }
    }

    override fun submit(intent: LyricPreparationIntent) {
        when (intent) {
            is LyricPreparationIntent.SelectFormatOverride -> {
                updateSelection { current ->
                    val nextOverrides = if (intent.preferTtml == null) {
                        current.formatOverrides - intent.songKey
                    } else {
                        current.formatOverrides + (intent.songKey to intent.preferTtml)
                    }
                    current.copy(formatOverrides = nextOverrides)
                }
            }
            is LyricPreparationIntent.ApplySourceMode -> {
                updateSelection { current ->
                    val nextOverrides = if (intent.clearOverrideSongKey != null) {
                        current.formatOverrides - intent.clearOverrideSongKey
                    } else {
                        current.formatOverrides
                    }
                    current.copy(
                        formatOverrides = nextOverrides,
                        pendingSourceMode = intent.mode
                    )
                }
            }
            is LyricPreparationIntent.ForceReload -> {
                mutableReloadTrigger.value = intent.songKey to reloadSequence.incrementAndGet()
            }
        }
    }

    fun clearPendingSourceMode(expectedMode: Int) {
        updateSelection { current ->
            if (current.pendingSourceMode == expectedMode) current.copy(pendingSourceMode = null)
            else current
        }
    }

    fun begin(instance: Long, songKey: String?, loading: Boolean = songKey != null): Long {
        val old = mutable.value
        val version = old.version + 1
        mutable.value = if (old.instance == instance && old.songKey == songKey) {
            old.copy(version = version, loading = loading)
        } else {
            PublishedPlaybackLyrics(
                instance = instance,
                version = version,
                songKey = songKey,
                loading = loading
            )
        }
        return version
    }

    fun publish(
        instance: Long,
        songKey: String,
        prepared: PreparedPlaybackLyrics,
        expectedVersion: Long? = null,
        loaded: LoadedLyrics? = null,
        formatAvailability: MusicRepository.LyricFormatAvailability = MusicRepository.LyricFormatAvailability(),
        preferTtml: Boolean? = null
    ): Boolean {
        val old = mutable.value
        if (old.instance != instance || old.songKey != songKey || (expectedVersion != null && old.version != expectedVersion)) {
            return false
        }
        mutable.value = old.copy(
            version = old.version + 1,
            loaded = loaded,
            prepared = prepared,
            formatAvailability = formatAvailability,
            preferTtml = preferTtml,
            loading = false
        )
        return true
    }

    internal fun resetForTest() {
        mutable.value = PublishedPlaybackLyrics()
        synchronized(this) {
            mutableSelection.value = LyricSelectionState()
            mutableFormatOverrides.value = emptyMap()
        }
        mutableReloadTrigger.value = null to 0L
    }
}

/**
 * Selects whether a [PublishedPlaybackLyrics] snapshot matches the currently active song in the UI.
 * Returns null if the service is offline or the published snapshot belongs to a different song.
 */
internal fun selectPublishedLyricsForSong(
    activeSongKey: String?,
    published: PublishedPlaybackLyrics
): PublishedPlaybackLyrics? {
    if (published.instance <= 0L || activeSongKey == null) return null
    return published.takeIf { it.songKey == activeSongKey }
}
