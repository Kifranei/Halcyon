package com.ella.music.data.lyrics.display

import com.ella.music.data.lyrics.LyricDocumentLoader
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.web.buildWebLyricsV2Json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalTimingAllocatorTest {

    private fun loadTtml(xml: String) =
        requireNotNull(LyricDocumentLoader.load(xml, LyricSource.InMemory)) {
            "Expected TTML to load"
        }

    @Test
    fun mixedTimedAndUntimedTtmlPreservesUntimedPrefixAndRangesInNativeAndWebV2() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xml:lang="zh"><body><div>
            <p begin="1s" end="8s">前<span begin="2s" end="4s">甲</span>中<span begin="5s" end="7s">乙</span>后</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = loadTtml(ttml)
        val prepared = preparePlaybackLyrics(loaded)
        val line = prepared.lines.single()

        assertEquals("前甲中乙后", line.text)
        assertTrue(line.hasAuthoredBodyTiming)
        assertEquals(listOf("前", "甲", "中", "乙", "后"), line.parts.map { it.text })
        assertEquals(
            listOf("前", "甲", "中", "乙", "后"),
            line.parts.map { line.text.substring(it.from, it.until) }
        )
        assertEquals(listOf(0..1, 1..2, 2..3, 3..4, 4..5), line.parts.map { it.from..it.until })

        // Source timestamps stay null for untimed segments.
        assertEquals(listOf(null, 2_000L, null, 5_000L, null), line.parts.map { it.sourceStartMs })
        assertEquals(listOf(null, 4_000L, null, 7_000L, null), line.parts.map { it.sourceEndMs })

        // Allocated display timestamps fill the gaps cleanly.
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 5_000L, 7_000L), line.parts.map { it.startMs })
        assertEquals(listOf(2_000L, 4_000L, 5_000L, 7_000L, 8_000L), line.parts.map { it.endMs })

        // Web v2 JSON matches exact text, ranges, nullable source timings, and allocated ranges.
        val json = Json.parseToJsonElement(buildWebLyricsV2Json(loaded.document)).jsonObject
        val v2Line = json["lines"]!!.jsonArray.single().jsonObject
        assertEquals("前甲中乙后", v2Line["text"]!!.jsonPrimitive.content)
        val words = v2Line["words"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("前", "甲", "中", "乙", "后"), words.map { it["text"]!!.jsonPrimitive.content })
        assertEquals(listOf(0, 1, 2, 3, 4), words.map { it["from"]!!.jsonPrimitive.int })
        assertEquals(listOf(1, 2, 3, 4, 5), words.map { it["until"]!!.jsonPrimitive.int })
        assertEquals(JsonNull, words[0]["sourceStartMs"])
        assertEquals(1_000, words[0]["startMs"]!!.jsonPrimitive.int)
        assertEquals(2_000, words[0]["endMs"]!!.jsonPrimitive.int)
    }

    @Test
    fun duplicateCharactersAndPunctuationPrefixKeepExactSlicesAndNoDurationOnPunctuation() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="1s" end="6s">「前甲<span begin="2s" end="3s">甲</span><span begin="4s" end="5s">甲</span>。」</p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        assertEquals("「前甲甲甲。」", line.text)
        assertEquals(line.text, line.parts.joinToString("") { it.text })
        line.parts.forEach { part ->
            assertEquals(part.text, line.text.substring(part.from, part.until))
        }
        // Leading punctuation + untimed prefix "「前甲" shares [1000, 2000]: "「" takes 0 duration.
        val openQuote = line.parts.first()
        assertEquals("「前甲", openQuote.text)
        assertEquals(1_000L, openQuote.startMs)
        assertEquals(2_000L, openQuote.endMs)
        // Trailing punctuation does not occupy [5000, 6000].
        val closePunct = line.parts.last()
        assertEquals("。」", closePunct.text)
        assertEquals(5_000L, closePunct.startMs)
        assertEquals(5_000L, closePunct.endMs)
    }

    @Test
    fun missingLineStartWithUntimedPrefixDoesNotInventIntroFromZero() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p end="18s">前<span begin="14s" end="16s">甲</span>后</p>
            </div></body></tt>
        """.trimIndent()
        val line = preparePlaybackLyrics(loadTtml(ttml)).lines.single()
        assertEquals(14_000L, line.timeMs)
        assertEquals(14_000L, line.parts[0].startMs)
        assertEquals(14_000L, line.parts[0].endMs)
        assertNull(line.parts[0].sourceStartMs)
        assertEquals(14_000L, line.parts[1].startMs)
        assertEquals(16_000L, line.parts[1].endMs)
        assertEquals(16_000L, line.parts[2].startMs)
        assertEquals(18_000L, line.parts[2].endMs)
    }

    @Test
    fun contiguousMissingRunWithSingleSidedStartSplitsEvenly() {
        // 甲 1-?, 乙 ?-?, 丙 4-5 -> 甲 gets 1000..2500, 乙 gets 2500..4000, 丙 keeps 4000..5000.
        val slots = listOf(
            TimingSlot(startMs = 1_000L, endMs = null, weight = 1),
            TimingSlot(startMs = null, endMs = null, weight = 1),
            TimingSlot(startMs = 4_000L, endMs = 5_000L, weight = 1)
        )
        val allocated = allocateInternalTimings(slots, parentStartMs = 1_000L, parentEndMs = 5_000L)
        assertEquals(AllocatedTimeRange(1_000L, 2_500L), allocated[0])
        assertEquals(AllocatedTimeRange(2_500L, 4_000L), allocated[1])
        assertEquals(AllocatedTimeRange(4_000L, 5_000L), allocated[2])
    }

    @Test
    fun overlappingNeighborsLeaveMissingPartStaticWithoutShiftingAuthoredTimes() {
        val slots = listOf(
            TimingSlot(startMs = 1_000L, endMs = 5_000L, weight = 1),
            TimingSlot(startMs = null, endMs = null, weight = 1),
            TimingSlot(startMs = 3_000L, endMs = 6_000L, weight = 1)
        )
        val allocated = allocateInternalTimings(slots, parentStartMs = 1_000L, parentEndMs = 6_000L)
        assertEquals(AllocatedTimeRange(1_000L, 5_000L), allocated[0])
        assertEquals(AllocatedTimeRange(null, null), allocated[1])
        assertEquals(AllocatedTimeRange(3_000L, 6_000L), allocated[2])
    }

    @Test
    fun zeroDurationSiblingRemainsFixedBoundaryAndWholeUntimedGroupStaysNull() {
        val withZero = listOf(
            TimingSlot(startMs = 18_000L, endMs = 18_000L, weight = 1),
            TimingSlot(startMs = 22_000L, endMs = 23_000L, weight = 1)
        )
        assertEquals(
            listOf(AllocatedTimeRange(18_000L, 18_000L), AllocatedTimeRange(22_000L, 23_000L)),
            allocateInternalTimings(withZero, parentStartMs = 18_000L, parentEndMs = 24_000L)
        )

        val allUntimed = listOf(
            TimingSlot(startMs = null, endMs = null, weight = 2),
            TimingSlot(startMs = null, endMs = null, weight = 2)
        )
        assertEquals(
            listOf(AllocatedTimeRange(null, null), AllocatedTimeRange(null, null)),
            allocateInternalTimings(allUntimed, parentStartMs = 1_000L, parentEndMs = 5_000L)
        )
    }

    @Test
    fun trailingUntimedPunctuationDoesNotExtendSongEndWhileUntimedSingableTextDoes() {
        val punctTail = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="180s"><span begin="180s" end="182s">终</span>。</p>
            </div></body></tt>
        """.trimIndent()
        val punctLine = preparePlaybackLyrics(loadTtml(punctTail), songDurationMs = 185_000L).lines.single()
        assertEquals(182_000L, punctLine.endMs)
        assertEquals(182_000L, punctLine.parts.last().startMs)
        assertEquals(182_000L, punctLine.parts.last().endMs)

        val wordTail = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="180s"><span begin="180s" end="182s">终</span>曲</p>
            </div></body></tt>
        """.trimIndent()
        val wordLine = preparePlaybackLyrics(loadTtml(wordTail), songDurationMs = 185_000L).lines.single()
        assertEquals(185_000L, wordLine.endMs)
        assertTrue(wordLine.inferredEnd)
        assertEquals(182_000L, wordLine.parts.last().startMs)
        assertEquals(185_000L, wordLine.parts.last().endMs)
        assertFalse(wordLine.parts.last().sourceEndMs != null)
    }

    @Test
    fun userOffsetAndSongDurationUpdateReallocateInferredGapsCleanly() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xml:lang="zh"><body><div>
            <p begin="10s"><span begin="10s">甲</span>乙</p>
            </div></body></tt>
        """.trimIndent()
        val loaded = loadTtml(ttml)
        val shifted = preparePlaybackLyrics(loaded, userOffsetMs = 500L, songDurationMs = 14_000L).lines.single()
        assertEquals(10_500L, shifted.timeMs)
        assertEquals(14_500L, shifted.endMs)
        assertEquals(10_500L, shifted.parts[0].startMs)
        assertEquals(12_500L, shifted.parts[0].endMs)
        assertEquals(12_500L, shifted.parts[1].startMs)
        assertEquals(14_500L, shifted.parts[1].endMs)
    }

    @Test
    fun bodyMissingEndpointsHonorKnownChildRubyBounds() {
        val slots = listOf(
            TimingSlot(startMs = 1_000L, endMs = 2_000L, weight = 1),
            TimingSlot(
                startMs = null,
                endMs = null,
                weight = 2,
                minInnerStartMs = 1_800L,
                maxInnerEndMs = 4_200L
            ),
            TimingSlot(startMs = 4_000L, endMs = 5_000L, weight = 1)
        )
        val allocated = allocateInternalTimings(slots, parentStartMs = 1_000L, parentEndMs = 5_000L)
        assertEquals(AllocatedTimeRange(1_800L, 4_200L), allocated[1])
    }
}
