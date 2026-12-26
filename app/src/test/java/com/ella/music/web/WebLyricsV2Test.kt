package com.ella.music.web

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.display.preparePlaybackLyrics
import com.ella.music.data.lyrics.display.toExternalLyricLines
import com.ella.music.data.lyrics.document.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class WebLyricsV2Test {
    @Test fun preservesIndependentVocalIdsNullableTimingAndRubyWithoutPhoneOffset() {
        val main = Vocal(
            "same",
            agentIds = listOf("v1"),
            startMs = 1_000,
            endMs = 4_000,
            units = listOf(
                TextUnit(
                    "命",
                    1_000,
                    4_000,
                    listOf(
                        RubyPart("い", 1_000, 2_000),
                        RubyPart("の", 2_000, 3_000),
                        RubyPart("ち", 3_000, 4_000)
                    )
                )
            ),
            transliterations = listOf(
                CompanionTrack(
                    CompanionKind.TRANSLITERATION,
                    origin = CompanionOrigin.HEADER,
                    parts = listOf(TrackPart("inochi", 1_000, 4_000))
                )
            )
        )
        val bg = Vocal("same", startMs = 2_000, endMs = 3_000, units = listOf(TextUnit("echo", 2_000, 3_000)))
        val doc = LyricDocument(
            LyricFormat.TTML,
            fileOffsetMs = 100,
            agents = listOf(LyricAgent("v1", name = "Lead singer")),
            lines = listOf(
                DocumentLine("same", primary = main, backgrounds = listOf(bg)),
                DocumentLine("same", primary = Vocal("same", units = listOf(TextUnit("untimed"))))
            )
        )
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(doc)).jsonObject
        assertEquals(2, json["version"]!!.jsonPrimitive.int)
        assertEquals("Lead singer", json["agents"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        val lines = json["lines"]!!.jsonArray.map { it.jsonObject }
        assertEquals(3, lines.size)
        assertEquals(3, lines.map { it["id"]!!.jsonPrimitive.content }.distinct().size)
        val primary = lines.single { it["text"]!!.jsonPrimitive.content == "命" }
        val background = lines.single { it["role"]!!.jsonPrimitive.content == "background" }
        assertEquals(primary["groupId"], background["groupId"])
        assertEquals(900, primary["timeMs"]!!.jsonPrimitive.int)
        assertEquals(3900, primary["endMs"]!!.jsonPrimitive.int)
        assertEquals(3, primary["words"]!!.jsonArray.single().jsonObject["ruby"]!!.jsonArray.size)
        assertEquals(JsonNull, lines.single { it["text"]!!.jsonPrimitive.content == "untimed" }["sourceStartMs"])
        assertEquals(JsonNull, lines.single { it["text"]!!.jsonPrimitive.content == "untimed" }["timeMs"])
    }

    @Test fun sameTimestampBilingualLrcPreservesTranslationAcrossNativeWebV1AndWebV2() {
        val lrc = "[00:01.00]Hello world\n[00:01.00]你好世界"
        val loaded = LyricDocumentLoader.load(lrc, LyricSource.InMemory)!!
        val prepared = preparePlaybackLyrics(loaded)

        // Native
        assertEquals(1, prepared.lines.size)
        assertEquals("Hello world", prepared.lines.single().text)
        assertEquals("你好世界", prepared.lines.single().translation)

        // Web v1 / External projection
        val external = prepared.toExternalLyricLines()
        assertEquals(1, external.size)
        assertEquals("Hello world", external.single().primary.text)
        assertEquals("你好世界", external.single().primary.translation)

        // Web v2
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document)).jsonObject
        val v2Lines = json["lines"]!!.jsonArray.map { it.jsonObject }
        assertEquals(1, v2Lines.size)
        assertEquals("Hello world", v2Lines.single()["text"]!!.jsonPrimitive.content)
        assertEquals("你好世界", v2Lines.single()["translation"]!!.jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test fun sameTextDifferentLanguageAndTimingCompanionsDoNotCollideInWebV2() {
        val v1 = Vocal(
            id = "v1",
            startMs = 1_000,
            endMs = 3_000,
            units = listOf(TextUnit("光", 1_000, 3_000)),
            transliterations = listOf(
                CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    language = "ja-Latn",
                    origin = CompanionOrigin.HEADER,
                    parts = listOf(TrackPart("hikari", 1_000, 3_000))
                ),
                CompanionTrack(
                    kind = CompanionKind.TRANSLITERATION,
                    language = "ja-Hira",
                    origin = CompanionOrigin.INLINE,
                    parts = listOf(TrackPart("hikari", 1_200, 2_800))
                )
            )
        )
        val doc = LyricDocument(
            LyricFormat.TTML,
            lines = listOf(DocumentLine("p1", primary = v1))
        )
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(doc)).jsonObject
        val line = json["lines"]!!.jsonArray.single().jsonObject
        val pronWords = line["pronunciation"]!!.jsonObject["parts"]!!.jsonArray
        assertEquals(1, pronWords.size)
        assertEquals("hikari", pronWords.single().jsonObject["text"]!!.jsonPrimitive.content)
        // Selected track timing must match the selected companion directly (1000..3000), not a wrong reverse lookup.
        assertEquals(1_000, pronWords.single().jsonObject["startMs"]!!.jsonPrimitive.int)
        assertEquals(3_000, pronWords.single().jsonObject["endMs"]!!.jsonPrimitive.int)
    }

    @Test fun pureBackgroundParagraphPreservesExplicitParagraphEndInWebV2() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div>
                  <p begin="1s" end="4s"><span ttm:role="x-bg">(ah)</span></p>
                </div>
              </body>
            </tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
        for (duration in listOf(null, 250_000L)) {
            val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document, songDurationMs = duration)).jsonObject
            val line = json["lines"]!!.jsonArray.single().jsonObject
            assertEquals("background", line["role"]!!.jsonPrimitive.content)
            assertEquals(1_000, line["timeMs"]!!.jsonPrimitive.int)
            assertEquals(4_000, line["endMs"]!!.jsonPrimitive.int)
            assertEquals(4_000, line["sourceEndMs"]!!.jsonPrimitive.int)
        }
    }

    @Test fun ttmlBackgroundMatrixMatchesPureBoundsAndNullMixedSourceStartInWebV2() {
        fun bgLine(lead: String, bgInner: String): JsonObject {
            val ttml = """
                <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                  <body><div>
                    <p begin="1s" end="4s">$lead<span ttm:role="x-bg">$bgInner</span></p>
                    <p begin="7s">Next</p>
                  </div></body>
                </tt>
            """.trimIndent()
            val loaded = LyricDocumentLoader.load(ttml, LyricSource.InMemory)!!
            val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document, songDurationMs = 250_000L)).jsonObject
            return json["lines"]!!.jsonArray.map { it.jsonObject }.single { it["role"]!!.jsonPrimitive.content == "background" }
        }

        val pureUntimed = bgLine("", "(ah)")
        assertEquals(1_000, pureUntimed["sourceStartMs"]!!.jsonPrimitive.int)
        assertEquals(4_000, pureUntimed["sourceEndMs"]!!.jsonPrimitive.int)
        assertEquals(1_000, pureUntimed["timeMs"]!!.jsonPrimitive.int)
        assertEquals(4_000, pureUntimed["endMs"]!!.jsonPrimitive.int)

        val pureTimed = bgLine("", "<span begin=\"2s\" end=\"3s\">ah</span>")
        assertEquals(1_000, pureTimed["sourceStartMs"]!!.jsonPrimitive.int)
        assertEquals(4_000, pureTimed["sourceEndMs"]!!.jsonPrimitive.int)
        assertEquals(1_000, pureTimed["timeMs"]!!.jsonPrimitive.int)
        assertEquals(4_000, pureTimed["endMs"]!!.jsonPrimitive.int)
        assertEquals(2_000, pureTimed["words"]!!.jsonArray.single().jsonObject["sourceStartMs"]!!.jsonPrimitive.int)
        assertEquals(3_000, pureTimed["words"]!!.jsonArray.single().jsonObject["sourceEndMs"]!!.jsonPrimitive.int)

        val mixedUntimed = bgLine("Lead", "(ah)")
        assertEquals(JsonNull, mixedUntimed["sourceStartMs"])
        assertEquals(JsonNull, mixedUntimed["sourceEndMs"])
        assertEquals(1_000, mixedUntimed["timeMs"]!!.jsonPrimitive.int)
        assertEquals(4_000, mixedUntimed["endMs"]!!.jsonPrimitive.int)
        assertTrue(mixedUntimed["inferredEnd"]!!.jsonPrimitive.boolean)

        val mixedTimed = bgLine("Lead", "<span begin=\"2s\" end=\"3s\">ah</span>")
        assertEquals(2_000, mixedTimed["sourceStartMs"]!!.jsonPrimitive.int)
        assertEquals(3_000, mixedTimed["sourceEndMs"]!!.jsonPrimitive.int)
        assertEquals(2_000, mixedTimed["timeMs"]!!.jsonPrimitive.int)
        assertEquals(3_000, mixedTimed["endMs"]!!.jsonPrimitive.int)
    }

    @Test fun missingDocumentHasVersionedEmptyPayload() {
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(null as LyricDocument?)).jsonObject
        assertEquals(2, json["version"]!!.jsonPrimitive.int)
        assertTrue(json["lines"]!!.jsonArray.isEmpty())
    }

    @Test fun webV2DistinguishesSourceWordEndsFromInferredAndAppliesSongDuration() {
        val loaded = LyricDocumentLoader.load("[00:01.00]One<00:02.00>Two\n[00:15.00]Three", LyricSource.InMemory)!!
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document, songDurationMs = 30_000L)).jsonObject
        val lines = json["lines"]!!.jsonArray.map { it.jsonObject }
        assertEquals(2, lines.size)
        val first = lines[0]
        assertEquals(15_000, first["endMs"]!!.jsonPrimitive.int)
        assertEquals(JsonNull, first["sourceEndMs"])
        val words = first["words"]!!.jsonArray.map { it.jsonObject }
        val two = words.last()
        assertEquals(2_000, two["startMs"]!!.jsonPrimitive.int)
        assertEquals(15_000, two["endMs"]!!.jsonPrimitive.int)
        assertEquals(JsonNull, two["sourceEndMs"])
        assertTrue(two["inferredEnd"]!!.jsonPrimitive.boolean)

        val second = lines[1]
        assertEquals(30_000, second["endMs"]!!.jsonPrimitive.int)
        assertTrue(second["inferredEnd"]!!.jsonPrimitive.boolean)
    }

    @Test fun webV2IncludesHoldMsAndNormalizesNegativeSentinel() {
        val defaultJson = Json.parseToJsonElement(buildWebLyricsV2Json(null as LyricDocument?)).jsonObject
        assertEquals(800, defaultJson["holdMs"]!!.jsonPrimitive.int)

        val zeroJson = Json.parseToJsonElement(buildWebLyricsV2Json(null as LyricDocument?, holdMs = 0)).jsonObject
        assertEquals(0, zeroJson["holdMs"]!!.jsonPrimitive.int)

        val infiniteJson = Json.parseToJsonElement(buildWebLyricsV2Json(null as LyricDocument?, holdMs = -5)).jsonObject
        assertEquals(-1, infiniteJson["holdMs"]!!.jsonPrimitive.int)
    }
}
