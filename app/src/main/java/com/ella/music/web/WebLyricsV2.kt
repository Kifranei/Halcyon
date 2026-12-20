package com.ella.music.web

import com.ella.music.data.lyrics.display.projectDocumentToVocalLines
import com.ella.music.data.lyrics.display.withVocalPlaybackIntervals
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.model.LyricLineOrigin
import com.ella.music.data.model.LyricSourcePart
import com.ella.music.data.model.LyricSourceTrack
import kotlinx.serialization.json.*

/** v2 is a file projection: no phone offset, blacklist or opening metadata template. */
internal fun buildWebLyricsV2Json(document: LyricDocument?): String = buildJsonObject {
    put("version", 2)
    put("fileOffsetMs", document?.fileOffsetMs ?: 0)
    put("agents", buildJsonArray { document?.agents?.forEach { agent -> add(buildJsonObject {
        put("id", agent.id)
        put("type", agent.type)
        put("name", agent.name?.let(::JsonPrimitive) ?: JsonNull)
    }) } })
    put("lines", buildJsonArray {
        if (document == null) return@buildJsonArray
        projectDocumentToVocalLines(document).withVocalPlaybackIntervals().forEach { line ->
            val origin = line.origin ?: return@forEach
            val hasTiming = origin.startMs != null || origin.words.any { it.startMs != null }
            add(buildJsonObject {
                put("id", origin.id)
                put("groupId", origin.groupId)
                put("role", if (origin.background) "background" else "primary")
                put("agents", buildJsonArray { origin.agentIds.forEach { add(JsonPrimitive(it)) } })
                put("originalLineId", origin.originalLineId)
                put("originalVocalId", origin.originalVocalId)
                put("sourceStartMs", shiftedWebTime(origin.startMs, document.fileOffsetMs))
                put("sourceEndMs", shiftedWebTime(origin.endMs, document.fileOffsetMs))
                put("timeMs", if (hasTiming) JsonPrimitive(line.timeMs) else JsonNull)
                put("endMs", if (hasTiming) JsonPrimitive(line.endMs) else JsonNull)
                put("inferredEnd", line.inferredEnd)
                put("text", origin.text)
                put("words", webSourceParts(origin.text, origin.words, document.fileOffsetMs))
                put("pronunciation", selectedWebTrack(origin, "TRANSLITERATION", line.pronunciation, document.fileOffsetMs))
                put("translation", selectedWebTrack(origin, "TRANSLATION", line.translation, document.fileOffsetMs))
            })
        }
    })
}.toString()

private fun shiftedWebTime(time: Long?, offset: Long): JsonElement = time?.let { JsonPrimitive((it-offset).coerceAtLeast(0)) } ?: JsonNull

private fun selectedWebTrack(origin: LyricLineOrigin, kind: String, selected: String?, offset: Long): JsonElement {
    val track = origin.companions.firstOrNull { it.kind == kind &&
        it.text.filterNot(Char::isWhitespace) == selected.orEmpty().filterNot(Char::isWhitespace) } ?: return JsonNull
    return buildJsonObject {
        put("text", track.text)
        put("language", track.language?.let(::JsonPrimitive) ?: JsonNull)
        put("parts", webSourceParts(track.text, track.parts, offset))
    }
}

private fun webSourceParts(text: String, parts: List<LyricSourcePart>, offset: Long): JsonArray = buildJsonArray {
    parts.forEach { part -> add(buildJsonObject {
        put("from", part.from)
        put("until", part.until)
        put("text", text.substring(part.from, part.until))
        put("startMs", shiftedWebTime(part.startMs, offset))
        put("endMs", shiftedWebTime(part.endMs, offset))
        put("ruby", buildJsonArray { part.ruby.forEach { syllable -> add(buildJsonObject {
            put("text", syllable.text)
            put("startMs", shiftedWebTime(syllable.startMs, offset))
            put("endMs", shiftedWebTime(syllable.endMs, offset))
        }) } })
    }) }
}
