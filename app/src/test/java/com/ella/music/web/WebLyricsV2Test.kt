package com.ella.music.web

import com.ella.music.data.lyrics.document.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class WebLyricsV2Test {
    @Test fun preservesIndependentVocalIdsNullableTimingAndRubyWithoutPhoneOffset() {
        val main = Vocal("same", agentIds=listOf("v1"), startMs=1_000,endMs=4_000, units=listOf(TextUnit("命",1_000,4_000,
            listOf(RubyPart("い",1_000,2_000),RubyPart("の",2_000,3_000),RubyPart("ち",3_000,4_000)))),
            transliterations=listOf(CompanionTrack(CompanionKind.TRANSLITERATION,origin=CompanionOrigin.HEADER,
                parts=listOf(TrackPart("inochi",1_000,4_000)))))
        val bg = Vocal("same",startMs=2_000,endMs=3_000,units=listOf(TextUnit("echo",2_000,3_000)))
        val doc=LyricDocument(LyricFormat.TTML,fileOffsetMs=100,agents=listOf(LyricAgent("v1",name="Lead singer")),lines=listOf(DocumentLine("same",primary=main,backgrounds=listOf(bg)),
            DocumentLine("same",primary=Vocal("same",units=listOf(TextUnit("untimed"))))))
        val json=Json.parseToJsonElement(buildWebLyricsV2Json(doc)).jsonObject
        assertEquals(2,json["version"]!!.jsonPrimitive.int)
        assertEquals("Lead singer",json["agents"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        val lines=json["lines"]!!.jsonArray.map { it.jsonObject }
        assertEquals(3,lines.size)
        assertEquals(3,lines.map { it["id"]!!.jsonPrimitive.content }.distinct().size)
        val primary=lines.single { it["text"]!!.jsonPrimitive.content=="命" }
        val background=lines.single { it["role"]!!.jsonPrimitive.content=="background" }
        assertEquals(primary["groupId"],background["groupId"])
        assertEquals(900,primary["timeMs"]!!.jsonPrimitive.int)
        assertEquals(3900,primary["endMs"]!!.jsonPrimitive.int)
        assertEquals(3,primary["words"]!!.jsonArray.single().jsonObject["ruby"]!!.jsonArray.size)
        assertEquals(JsonNull,lines.single { it["text"]!!.jsonPrimitive.content=="untimed" }["sourceStartMs"])
        assertEquals(JsonNull,lines.single { it["text"]!!.jsonPrimitive.content=="untimed" }["timeMs"])
    }
    @Test fun missingDocumentHasVersionedEmptyPayload() {
        val json=Json.parseToJsonElement(buildWebLyricsV2Json(null)).jsonObject
        assertEquals(2,json["version"]!!.jsonPrimitive.int)
        assertTrue(json["lines"]!!.jsonArray.isEmpty())
    }
}
