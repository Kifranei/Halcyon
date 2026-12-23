package com.ella.music.ui.player
import com.ella.music.data.lyrics.loadAndProjectTtml

import com.ella.music.data.model.LyricLine
import com.ella.music.data.model.LyricRubyPart
import com.ella.music.data.model.LyricWord
import com.ella.music.data.model.SelectedCompanionTrack
import com.ella.music.data.model.TimedTextPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Apple Music TTML transliterations: "nan" spans exactly the word "なん" (JANE DOE, line 2). */
class AppleTtmlRubyAlignmentTest {
    private fun List<LyricRubyPart>.toPronSegments(): List<PreparedPronSegment> {
        var cursor = 0
        return map { part ->
            val from = cursor
            val until = from + part.text.length
            cursor = until + 1
            val timing = if (part.startMs != null && part.endMs != null && part.endMs >= part.startMs) {
                SegmentTiming.Timed(part.startMs, part.endMs)
            } else {
                SegmentTiming.Static
            }
            PreparedPronSegment(from, until, part.text, timing)
        }
    }

    @Test fun repeatedReadingsKeepTheirOwnOffsetsAndTimingGaps() {
        val parts = listOf(LyricRubyPart("na", 100L, 200L), LyricRubyPart("na", 300L, 400L))
        assertEquals(
            listOf(ReadingSpan(0, 2, 100L, 200L), ReadingSpan(3, 5, 300L, 400L)),
            readingSpans("na na", parts.toPronSegments())
        )
        assertTrue(readingSpans("na", parts.toPronSegments()).isEmpty())
        assertEquals(2, readingSpans("na na na", (parts + LyricRubyPart("na")).toPronSegments()).size)
        assertTrue(readingSpans("na na", parts.reversed().toPronSegments()).isEmpty())
        assertTrue(readingSpans("na", listOf(LyricRubyPart("na", endMs = 500)).toPronSegments()).isEmpty())
    }

    private val ttml = """<tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" itunes:timing="Word" xml:lang="ja"><head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal"><transliterations><transliteration xml:lang="ja-Latn"><text for="L2"><span begin="25.165" end="26.056" xmlns="http://www.w3.org/ns/ttml">nan</span><span begin="26.056" end="26.917" xmlns="http://www.w3.org/ns/ttml">te</span> <span begin="26.917" end="27.840" xmlns="http://www.w3.org/ns/ttml">suko</span><span begin="27.840" end="28.365" xmlns="http://www.w3.org/ns/ttml">shi</span></text></transliteration></transliterations></iTunesMetadata></metadata></head><body><div><p begin="25.165" end="28.365" itunes:key="L2" ttm:agent="v1"><span begin="25.165" end="26.056">なん</span><span begin="26.056" end="26.917">て</span><span begin="26.917" end="27.840">少</span><span begin="27.840" end="28.365">し</span></p></div></body></tt>"""

    @Test fun wholeWordReadingsStayOnTheirWords() {
        val line = loadAndProjectTtml(ttml)!!.lyrics.single { it.parts.isNotEmpty() }
        assertEquals(listOf("なん", "て", "少", "し"), line.parts.map { it.text.trim() })
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("nan", "te", "suko", "shi"),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString(" ") { it.text } }
        )
    }

    @Test fun splitCharactersStillUsedWhenReadingsDoNotAlign() {
        val line = loadAndProjectTtml(ttml)!!.lyrics.single { it.parts.isNotEmpty() }
        val firstPron = line.pronunciationTrack!!.parts.first()
        val unaligned = line.copy(
            pronunciationTrack = SelectedCompanionTrack(
                text = "nantesukoshi",
                parts = listOf(
                    firstPron.copy(
                        from = 0,
                        until = 12,
                        text = "nantesukoshi",
                        sourceEndMs = line.parts.last().endMs,
                        endMs = line.parts.last().endMs
                    )
                )
            )
        )
        val prepared = prepareVocalForRender(
            unaligned,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.SeparateRow)
    }

    @Test fun severalReadingsInsideOneWordAreJoined() {
        val line = LyricLine(
            timeMs = 24_001L,
            endMs = 26_815L,
            text = "を 今も思い",
            parts = listOf(
                TimedTextPart(0, 1, "を", 24001, 24505, 24001, 24505),
                TimedTextPart(1, 4, " 今も", 24953, 26141, 24953, 26141),
                TimedTextPart(4, 6, "思い", 26141, 26815, 26141, 26815)
            ),
            pronunciationTrack = SelectedCompanionTrack(
                text = "o ima mo omoi",
                parts = listOf(
                    TimedTextPart(0, 1, "o", 24001, 24505, 24001, 24505),
                    TimedTextPart(2, 5, "ima", 24953, 25547, 24953, 25547),
                    TimedTextPart(6, 8, "mo", 25547, 26141, 25547, 26141),
                    TimedTextPart(9, 13, "omoi", 26141, 26815, 26141, 26815)
                )
            )
        )
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("o", "ima mo", "omoi"),
            prepared.segments.map { seg -> seg.inlinePronRuns.joinToString(" ") { it.text } }
        )
    }

    // Exact word and reading spans from the supplied Hallelujah FLAC, including Latin "So".
    private fun hallelujahLine() = loadAndProjectTtml("""
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word">
          <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
            <transliterations><transliteration xml:lang="en-Latn"><text for="L19">
              <span begin="1:17.130" end="1:17.320">ソー</span>
              <span begin="1:18.970" end="1:19.880">さくら</span>
              <span begin="1:19.880" end="1:20.370">うみ</span>
              <span begin="1:20.370" end="1:21.090">もみじ</span>
              <span begin="1:21.090" end="1:21.260">ゆき</span>
              <span begin="1:21.260" end="1:21.500">け</span>
              <span begin="1:21.500" end="1:22.070">しょう</span>
            </text></transliteration></transliterations>
          </iTunesMetadata></metadata></head>
          <body><div><p begin="1:17.130" end="1:22.070" itunes:key="L19">
            <span begin="1:17.130" end="1:17.320">So</span> <span begin="1:17.320" end="1:17.870">ベ</span><span begin="1:17.870" end="1:18.010">リ</span><span begin="1:18.010" end="1:18.160">ー</span> <span begin="1:18.160" end="1:18.320">ベ</span><span begin="1:18.320" end="1:18.470">リ</span><span begin="1:18.470" end="1:18.620">ー</span> <span begin="1:18.970" end="1:19.880">桜</span> <span begin="1:19.880" end="1:20.370">海</span> <span begin="1:20.370" end="1:21.090">紅葉</span> <span begin="1:21.090" end="1:21.260">雪</span><span begin="1:21.260" end="1:21.500">化</span><span begin="1:21.500" end="1:22.070">粧</span>
          </p></div></body>
        </tt>
    """.trimIndent())!!.lyrics.single()

    @Test fun kanaReadingOfLatinSoKeepsItsSourceWordTiming() {
        val line = hallelujahLine()
        val firstPron = line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }.first()
        assertEquals("ソー", firstPron.text.trim())
        assertEquals(77_130L, firstPron.startMs)
        assertEquals(77_320L, firstPron.endMs)
    }

    @Test fun sparseReadingsAndCompoundMomijiStayOnTheirOriginalWords() {
        val line = hallelujahLine()
        val prepared = prepareVocalForRender(
            line,
            VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
        )
        assertTrue(prepared.pronunciation is PreparedPronunciation.Inline)
        assertEquals(
            listOf("ソー", "", "", "", "", "", "", "さくら", "うみ", "もみじ", "ゆき", "け", "しょう"),
            prepared.segments.filter { it.text.isNotBlank() }.map { seg ->
                seg.inlinePronRuns.joinToString(" ") { it.text }
            }
        )
        val pronParts = line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }
        assertEquals(80_370L, pronParts[3].startMs)
        assertEquals(81_090L, pronParts[3].endMs)
    }

    @Test fun kanaKeepsOriginalWordTimesWhenDisplayWordsIncludeTimedPunctuation() {
        for (inline in listOf(false, true)) {
            val lines = punctuatedLatinRubyLines(inline)
            assertEquals(listOf("Lie, Lie, Lie, Lie,", "Why? Why? Why? Why?", "曖昧, My, Mine"),
                lines.map { it.text })
            val expectedReadings = listOf(
                List(4) { "ライ" }, List(4) { "ワイ" }, listOf("あい", "まい", "マイ", "マイン")
            )
            val expectedEnds = listOf(
                listOf(16291L, 16730L, 17389L, 17790L),
                listOf(18301L, 18605L, 19295L, 19720L),
                listOf(34137L, 34289L, 34907L, 35547L)
            )
            val preparedLines = lines.mapIndexed { index, line ->
                val pronParts = line.pronunciationTrack!!.parts.filter { it.text.isNotBlank() }
                assertEquals(expectedReadings[index], pronParts.map { it.text.trim() })
                assertEquals(expectedEnds[index], pronParts.map { it.endMs })
                assertEquals(line.text, line.parts.joinToString("") { it.text })
                prepareVocalForRender(
                    line,
                    VocalRenderConfig(showPronunciation = true, alignPronunciation = true)
                ).also { assertTrue(it.pronunciation is PreparedPronunciation.Inline) }
            }
            assertEquals(
                listOf(16291L, 16340L, 16730L, 16861L, 17389L, 17450L, 17790L, 17866L),
                lines[0].parts.filter { it.text.isNotBlank() }.map { it.endMs }
            )
            assertEquals(
                listOf("ライ", "", "ライ", "", "ライ", "", "ライ", ""),
                preparedLines[0].segments.filter { it.text.isNotBlank() }.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
            )
            assertEquals(
                listOf("ワイ", "", "ワイ", "", "ワイ", "", "ワイ", ""),
                preparedLines[1].segments.filter { it.text.isNotBlank() }.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
            )
            assertEquals(
                listOf("あい", "まい", "", "マイ", "", "マイン"),
                preparedLines[2].segments.filter { it.text.isNotBlank() }.map { seg -> seg.inlinePronRuns.joinToString("") { it.text } }
            )
        }
    }

    @Test fun punctuationExceptionDoesNotAcceptAPartialPhraseOrKanjiReading() {
        val reading = listOf(TimedTextPart(0, 2, "ライ", 0, 200, 0, 200))
        for (punctuation in listOf(",", "?", "，", "？", "!", "…")) {
            val seg = PreparedBodySegment(0, 0, 4 + punctuation.length, "Lie$punctuation ", SegmentTiming.Timed(0, 400), 0, emptyList(), emptyList())
            val aligned = alignPronunciationToBodySegments(listOf(seg), reading)
            assertEquals(listOf("ライ"), aligned?.get(0)?.map { it.text })
        }
        for (text in listOf("Lie", "Hello world?", "紅葉？")) {
            val seg = PreparedBodySegment(0, 0, text.length, text, SegmentTiming.Timed(0, 400), 0, emptyList(), emptyList())
            assertNull(alignPronunciationToBodySegments(listOf(seg), reading))
        }
    }
}

/** Minimal word/reading spans from the supplied Lie, Lie, Lie MP3, without the full song. */
internal fun punctuatedLatinRubyLines(inlinePronunciation: Boolean = false): List<LyricLine> {
    val main = listOf(
        listOf(LyricWord("Lie", 16147, 16291), LyricWord(",", 16291, 16340),
            LyricWord("Lie", 16340, 16730), LyricWord(",", 16730, 16861),
            LyricWord("Lie", 16861, 17389), LyricWord(",", 17389, 17450),
            LyricWord("Lie", 17450, 17790), LyricWord(",", 17790, 17866)),
        listOf(LyricWord("Why", 18073, 18301), LyricWord("?", 18301, 18377),
            LyricWord("Why", 18377, 18605), LyricWord("?", 18605, 18683),
            LyricWord("Why", 18683, 19295), LyricWord("?", 19295, 19501),
            LyricWord("Why", 19501, 19720), LyricWord("?", 19720, 19794)),
        listOf(LyricWord("曖", 33730, 34137), LyricWord("昧", 34137, 34289),
            LyricWord(",", 34289, 34441), LyricWord("My", 34441, 34907),
            LyricWord(",", 34907, 35141), LyricWord("Mine", 35141, 35547))
    )
    val readingTexts = listOf(List(4) { "ライ" }, List(4) { "ワイ" }, listOf("あい", "まい", "マイ", "マイン"))
    fun span(word: LyricWord) = "<span begin=\"${word.startMs}ms\" end=\"${word.endMs}ms\">${word.text}</span>"
    val readings = main.mapIndexed { index, words ->
        words.filter { it.text != "," && it.text != "?" }
            .mapIndexed { i, word -> span(word.copy(text = readingTexts[index][i])) }.joinToString("")
    }
    val metadata = if (inlinePronunciation) "" else main.indices.joinToString("") { index ->
        "<text for=\"L$index\">${readings[index]}</text>"
    }.let {
        "<head><metadata><iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">" +
            "<transliterations><transliteration xml:lang=\"en-Latn\">$it</transliteration>" +
            "</transliterations></iTunesMetadata></metadata></head>"
    }
    val paragraphs = main.mapIndexed { index, words ->
        val spans = words.mapIndexed { i, word ->
            span(word) + if (i != words.lastIndex && word.text in listOf(",", "?")) " " else ""
        }.joinToString("")
        val reading = if (inlinePronunciation) "<span ttm:role=\"x-roman\">${readings[index]}</span>" else ""
        "<p begin=\"${words.first().startMs}ms\" end=\"${words.last().endMs}ms\" itunes:key=\"L$index\">$spans$reading</p>"
    }.joinToString("")
    return loadAndProjectTtml("<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" " +
        "xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\" itunes:timing=\"Word\">" +
        "$metadata<body><div>$paragraphs</div></body></tt>")!!.lyrics
}
