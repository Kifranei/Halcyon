package com.ella.music.web

import com.ella.music.data.SettingsManager
import com.ella.music.data.lyrics.display.BaseVocalProjection
import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** v2 is a pure file projection: no phone offset, blacklist, or opening metadata template. */
internal fun buildWebLyricsV2Json(
    document: LyricDocument?,
    songDurationMs: Long? = null,
    holdMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS
): String = buildWebLyricsV2Json(
    projection = document?.let { projectDocumentToVocals(it, includeUntimed = true, songDurationMs = songDurationMs) },
    holdMs = holdMs
)

internal fun buildWebLyricsV2Json(
    projection: BaseVocalProjection?,
    holdMs: Int = SettingsManager.DEFAULT_LYRIC_LINE_END_HOLD_MS
): String = buildJsonObject {
    put("version", 2)
    put("fileOffsetMs", projection?.fileOffsetMs ?: 0L)
    put("holdMs", SettingsManager.normalizeLyricLineEndHoldMs(holdMs))
    put("agents", buildJsonArray {
        projection?.agents?.forEach { agent ->
            add(buildJsonObject {
                put("id", agent.id)
                put("type", agent.type)
                put("name", agent.name?.let(::JsonPrimitive) ?: JsonNull)
            })
        }
    })
    put("lines", buildJsonArray {
        if (projection == null) return@buildJsonArray
        projection.lines.forEach { line ->
            add(buildJsonObject {
                put("id", line.id)
                put("groupId", line.groupId)
                put("role", if (line.isBackground) "background" else "primary")
                put("agents", buildJsonArray { line.agentIds.forEach { add(JsonPrimitive(it)) } })
                put("originalLineId", line.originalLineId?.let(::JsonPrimitive) ?: JsonNull)
                put("originalVocalId", line.originalVocalId?.let(::JsonPrimitive) ?: JsonNull)
                put("sourceStartMs", line.sourceStartMs?.let(::JsonPrimitive) ?: JsonNull)
                put("sourceEndMs", line.sourceEndMs?.let(::JsonPrimitive) ?: JsonNull)
                put("timeMs", if (line.hasTiming) JsonPrimitive(line.timeMs) else JsonNull)
                put("endMs", if (line.hasTiming) JsonPrimitive(line.endMs) else JsonNull)
                put("inferredEnd", line.inferredEnd)
                put("text", line.text)
                put("words", webTimedParts(line.parts))
                put("pronunciation", selectedWebTrack(line.pronunciationTrack))
                put("translation", selectedWebTrack(line.translationTrack))
            })
        }
    })
}.toString()

private fun selectedWebTrack(track: SelectedCompanionTrack?): JsonElement {
    if (track == null) return JsonNull
    return buildJsonObject {
        put("text", track.text)
        put("language", track.language?.let(::JsonPrimitive) ?: JsonNull)
        put("parts", webTimedParts(track.parts))
    }
}

private fun webTimedParts(parts: List<TimedTextPart>): JsonArray = buildJsonArray {
    parts.forEach { part ->
        add(buildJsonObject {
            put("from", part.from)
            put("until", part.until)
            put("text", part.text)
            put("sourceStartMs", part.sourceStartMs?.let(::JsonPrimitive) ?: JsonNull)
            put("sourceEndMs", part.sourceEndMs?.let(::JsonPrimitive) ?: JsonNull)
            put("startMs", part.startMs?.let(::JsonPrimitive) ?: JsonNull)
            put("endMs", part.endMs?.let(::JsonPrimitive) ?: JsonNull)
            put("inferredEnd", part.startMs != null && part.sourceEndMs == null && part.endMs != null)
            put("ruby", buildJsonArray {
                part.ruby.forEach { syllable ->
                    add(buildJsonObject {
                        put("text", syllable.text)
                        put("startMs", syllable.startMs?.let(::JsonPrimitive) ?: JsonNull)
                        put("endMs", syllable.endMs?.let(::JsonPrimitive) ?: JsonNull)
                    })
                }
            })
        })
    }
}
