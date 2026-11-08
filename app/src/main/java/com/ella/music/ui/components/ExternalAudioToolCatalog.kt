package com.ella.music.ui.components

import com.ella.music.data.ExternalAudioToolConfig
import com.ella.music.data.ExternalAudioToolCustomApp
import com.ella.music.data.ExternalAudioToolLaunchMode

internal object ExternalAudioToolCatalog {
    fun metadataDefaultOrder(customApps: List<ExternalAudioToolCustomApp>): List<String> =
        listOf(
            TagEditorOptionIds.BUILTIN_CUSTOM_TAG,
            TagEditorOptionIds.LYRICO,
            TagEditorOptionIds.LUNABEAT_METADATA,
            TagEditorOptionIds.MUSIC_TAG,
            TagEditorOptionIds.SPOTIFLAC
        ) + customApps.map { it.id }

    fun lyricTimingDefaultOrder(customApps: List<ExternalAudioToolCustomApp>): List<String> =
        listOf(
            TagEditorOptionIds.BUILTIN_LYRIC_TIMING,
            TagEditorOptionIds.LUNABEAT_LYRIC_TIMING
        ) + customApps.map { it.id }

    fun tagDefaultOrder(
        kind: TagEditorOptionKind,
        customApps: List<ExternalAudioToolCustomApp>
    ): List<String> = when (kind) {
        TagEditorOptionKind.Metadata -> metadataDefaultOrder(customApps)
        TagEditorOptionKind.LyricTiming -> lyricTimingDefaultOrder(customApps)
    }

    fun tagConfig(
        raw: String,
        kind: TagEditorOptionKind,
        customApps: List<ExternalAudioToolCustomApp>
    ): ExternalAudioToolConfig = ExternalAudioToolConfig.parse(
        raw = raw,
        defaultOrder = tagDefaultOrder(kind, customApps),
        defaultLaunchMode = ExternalAudioToolLaunchMode.CurrentTask
    )

    fun orderedVisibleTagOptions(
        options: List<TagEditorOption>,
        kind: TagEditorOptionKind,
        rawConfig: String,
        customApps: List<ExternalAudioToolCustomApp>
    ): List<TagEditorOption> {
        val config = tagConfig(rawConfig, kind, customApps)
        val defaultOrder = tagDefaultOrder(kind, customApps)
        val byId = options.filter { it.kind == kind }.associateBy { it.id }
        val visible = config.visibleIds(defaultOrder).mapNotNull(byId::get)
        return visible.ifEmpty { defaultOrder.mapNotNull(byId::get) }
    }
}
