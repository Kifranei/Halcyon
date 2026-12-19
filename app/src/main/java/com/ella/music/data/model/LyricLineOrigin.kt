package com.ella.music.data.model

/** Source coordinates survive sorting, filtering, duplicate XML IDs and playback estimation. */
data class LyricLineOrigin(
    val groupId: String,
    val id: String,
    val paragraphIndex: Int,
    val vocalIndex: Int,
    val originalLineId: String,
    val originalVocalId: String,
    val background: Boolean,
    val agentIds: List<String>,
    val text: String,
    val startMs: Long?,
    val endMs: Long?,
    val words: List<LyricSourcePart>,
    val companions: List<LyricSourceTrack>
)

data class LyricSourcePart(
    val from: Int,
    val until: Int,
    val startMs: Long?,
    val endMs: Long?,
    val ruby: List<LyricRubyPart> = emptyList()
)

data class LyricSourceTrack(
    val kind: String,
    val language: String?,
    val text: String,
    val parts: List<LyricSourcePart>
)
