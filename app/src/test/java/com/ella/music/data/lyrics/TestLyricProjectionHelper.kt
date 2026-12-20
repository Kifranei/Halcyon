package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.projectDocumentToLines

import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.model.LyricLine

internal data class ProjectedLyricsTestResult(
    val document: LyricDocument?,
    val lyrics: List<LyricLine>,
    val title: String? = document?.metadata?.title,
    val artist: String? = document?.metadata?.artist,
    val album: String? = document?.metadata?.album,
    val offset: Long = document?.fileOffsetMs ?: 0L
)

internal fun loadAndProjectLyrics(
    raw: String,
    ignoreHeaderTags: Boolean = false,
    source: LyricSource = LyricSource.InMemory
): ProjectedLyricsTestResult {
    val loaded = LyricDocumentLoader.load(raw, source)
        ?: return ProjectedLyricsTestResult(document = null, lyrics = emptyList())
    val projected = projectDocumentToLines(
        document = loaded.document,
        preferences = PlaybackDisplayPreferences(ignoreHeaderTags = ignoreHeaderTags)
    )
    return ProjectedLyricsTestResult(
        document = loaded.document,
        lyrics = projected
    )
}

internal fun projectDocumentForTest(
    document: LyricDocument,
    ignoreHeaderTags: Boolean = false
): ProjectedLyricsTestResult? {
    val projected = projectDocumentToLines(
        document = document,
        preferences = PlaybackDisplayPreferences(ignoreHeaderTags = ignoreHeaderTags)
    )
    if (projected.isEmpty()) return null
    return ProjectedLyricsTestResult(
        document = document,
        lyrics = projected
    )
}

internal fun loadAndProjectTtml(
    xml: String,
    ignoreHeaderTags: Boolean = false
): ProjectedLyricsTestResult? {
    val loaded = LyricDocumentLoader.load(xml, LyricSource.InMemory) ?: return null
    if (loaded.document.sourceFormat != LyricFormat.TTML) return null
    return projectDocumentForTest(loaded.document, ignoreHeaderTags = ignoreHeaderTags)
}
