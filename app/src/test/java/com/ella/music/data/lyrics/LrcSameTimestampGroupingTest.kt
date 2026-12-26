package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.TrackPart
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcSameTimestampGroupingTest {

    @Test
    fun insertingOrDeletingThreeLineGroupDoesNotAlterOtherTwoLineGroups() {
        val baseLines = """
            [00:00.00]Secret, voice of my heart (秘密，我的心声)
            [00:00.00]- 仓木麻衣 (くらき まい)
            [00:01.00]Next original
            [00:01.00]下一行翻译
        """.trimIndent()

        val threeLineGroup = """
            [00:05.00]風が変わっても
            [00:05.00]かぜがかわっても
            [00:05.00]就算风向改变
        """.trimIndent()

        val withoutTriple = loadAndProjectLyrics(baseLines).lyrics
        val withTripleAtEnd = loadAndProjectLyrics("$baseLines\n$threeLineGroup").lyrics
        val withTripleAtStart = loadAndProjectLyrics(
            """
            [00:00.00]風が変わっても
            [00:00.00]かぜがかわっても
            [00:00.00]就算风向改变
            [00:01.00]Secret, voice of my heart (秘密，我的心声)
            [00:01.00]- 仓木麻衣 (くらき まい)
            [00:02.00]Next original
            [00:02.00]下一行翻译
            """.trimIndent()
        ).lyrics

        assertEquals(2, withoutTriple.size)
        assertEquals("Secret, voice of my heart (秘密，我的心声)", withoutTriple[0].text)
        assertEquals("- 仓木麻衣 (くらき まい)", withoutTriple[0].translation)
        assertNull(withoutTriple[0].pronunciation)

        assertEquals(3, withTripleAtEnd.size)
        assertEquals(withoutTriple[0].text, withTripleAtEnd[0].text)
        assertEquals(withoutTriple[0].translation, withTripleAtEnd[0].translation)
        assertEquals(withoutTriple[0].pronunciation, withTripleAtEnd[0].pronunciation)
        assertEquals(withoutTriple[1].text, withTripleAtEnd[1].text)
        assertEquals(withoutTriple[1].translation, withTripleAtEnd[1].translation)

        assertEquals(3, withTripleAtStart.size)
        assertEquals("Secret, voice of my heart (秘密，我的心声)", withTripleAtStart[1].text)
        assertEquals("- 仓木麻衣 (くらき まい)", withTripleAtStart[1].translation)
        assertNull(withTripleAtStart[1].pronunciation)
        assertEquals("Next original", withTripleAtStart[2].text)
        assertEquals("下一行翻译", withTripleAtStart[2].translation)
    }

    @Test
    fun vietnameseFirstAndChineseSecondPreservesOrderWithoutWordTiming() {
        val plainVietnamese = loadAndProjectLyrics(
            """
            [00:10.00]Khi màn đêm vừa buông
            [00:10.00]当夜幕降临
            """.trimIndent()
        ).lyrics.single()
        assertEquals("Khi màn đêm vừa buông", plainVietnamese.text)
        assertEquals("当夜幕降临", plainVietnamese.translation)
        assertNull(plainVietnamese.pronunciation)

        val asciiVietnamese = loadAndProjectLyrics(
            """
            [00:20.00]Noi vuc sau khong ten
            [00:20.00]在无名的深渊里
            """.trimIndent()
        ).lyrics.single()
        assertEquals("Noi vuc sau khong ten", asciiVietnamese.text)
        assertEquals("在无名的深渊里", asciiVietnamese.translation)
        assertNull(asciiVietnamese.pronunciation)
    }

    @Test
    fun singleExplicitWordTimedLineBeatsEarlierUntimedOrLineEndCompanion() {
        val singleUnitBeatsUntimed = loadAndProjectLyrics(
            """
            [00:01.00]你好
            [00:01.00]<00:01.00>Hello<00:02.00>
            """.trimIndent()
        ).lyrics.single()
        assertEquals("Hello", singleUnitBeatsUntimed.text)
        assertEquals("你好", singleUnitBeatsUntimed.translation)
        assertEquals(2000L, singleUnitBeatsUntimed.endMs)

        val standaloneEndDoesNotCountAsWordTimed = loadAndProjectLyrics(
            """
            [00:01.00]First line
            [00:02.00]
            [00:01.00]Second line
            """.trimIndent()
        ).lyrics.single()
        assertEquals("First line", standaloneEndDoesNotCountAsWordTimed.text)
        assertEquals("Second line", standaloneEndDoesNotCountAsWordTimed.translation)
        assertEquals(2000L, standaloneEndDoesNotCountAsWordTimed.endMs)

        val wordTimedBeatsStandaloneEnd = loadAndProjectLyrics(
            """
            [00:01.00]翻译在前
            [00:02.00]
            [00:01.00]<00:01.00>Hello world<00:02.50>
            """.trimIndent()
        ).lyrics.single()
        assertEquals("Hello world", wordTimedBeatsStandaloneEnd.text)
        assertEquals("翻译在前", wordTimedBeatsStandaloneEnd.translation)
    }

    @Test
    fun linesTenMsApartOrCollidingOnlyAfterOffsetClampDoNotMerge() {
        val tenMsApart = loadAndProjectLyrics(
            """
            [00:01.000]First line
            [00:01.010]Second line
            """.trimIndent()
        ).lyrics
        assertEquals(2, tenMsApart.size)
        assertEquals(listOf(1000L, 1010L), tenMsApart.map { it.timeMs })
        assertEquals(listOf<String?>(null, null), tenMsApart.map { it.translation })

        val offsetClamped = loadAndProjectLyrics(
            """
            [offset:2000]
            [00:00.500]First before clamp
            [00:01.000]Second before clamp
            """.trimIndent()
        ).lyrics
        assertEquals(2, offsetClamped.size)
        assertEquals(listOf("First before clamp", "Second before clamp"), offsetClamped.map { it.text })
        assertEquals(listOf(0L, 0L), offsetClamped.map { it.timeMs })
        assertEquals(listOf<String?>(null, null), offsetClamped.map { it.translation })

        val nonAdjacentSameTimestamp = loadAndProjectLyrics(
            """
            [00:01.00]Primary
            [00:02.00]Middle
            [00:01.00]Translation
            """.trimIndent()
        ).lyrics
        assertEquals(2, nonAdjacentSameTimestamp.size)
        assertEquals("Primary", nonAdjacentSameTimestamp[0].text)
        assertEquals("Translation", nonAdjacentSameTimestamp[0].translation)
        assertEquals("Middle", nonAdjacentSameTimestamp[1].text)
    }

    @Test
    fun distinctAgentsAndDualWordTimedRowsStayIndependentEvenWhenRomajiShaped() {
        val duet = loadAndProjectLyrics(
            """
            [00:01.00]v2: ku ra ki ma i
            [00:01.00]v1: 倉木麻衣
            """.trimIndent()
        ).lyrics
        assertEquals(2, duet.size)
        assertEquals(listOf("v2", "v1"), duet.map { it.agent })
        assertEquals(listOf("ku ra ki ma i", "倉木麻衣"), duet.map { it.text })
        assertTrue(duet.all { it.pronunciation == null && it.translation == null })

        val dualWordTimed = loadAndProjectLyrics(
            """
            [00:01.00]<00:01.00>倉<00:01.30>木<00:01.60>麻<00:01.90>衣<00:02.20>
            [00:01.00]<00:01.00>ku <00:01.30>ra <00:01.60>ki <00:01.90>ma <00:02.20>i<00:02.50>
            """.trimIndent()
        ).lyrics
        assertEquals(2, dualWordTimed.size)
        assertEquals(listOf("倉木麻衣", "ku ra ki ma i"), dualWordTimed.map { it.text })
        assertTrue(dualWordTimed.all { it.pronunciation == null && it.translation == null })
    }

    @Test
    fun pronunciationRecognitionUsesTwoAndThreeLineRules() {
        val pureKana = loadAndProjectLyrics("[00:01.00]倉木麻衣\n[00:01.00]くらき まい").lyrics.single()
        assertEquals("くらき まい", pureKana.pronunciation)
        assertNull(pureKana.translation)

        val tonedPinyin = loadAndProjectLyrics("[00:01.00]你好\n[00:01.00]nǐ hǎo").lyrics.single()
        assertEquals("nǐ hǎo", tonedPinyin.pronunciation)
        assertNull(tonedPinyin.translation)

        val spacedRomaji = loadAndProjectLyrics("[00:01.00]倉木麻衣\n[00:01.00]ku ra ki ma i").lyrics.single()
        assertEquals("ku ra ki ma i", spacedRomaji.pronunciation)
        assertNull(spacedRomaji.translation)

        val unspacedRomajiLongToken = loadAndProjectLyrics("[00:01.00]風変\n[00:01.00]kaze ga kawattemo").lyrics.single()
        assertEquals("kaze ga kawattemo", unspacedRomajiLongToken.pronunciation)
        assertNull(unspacedRomajiLongToken.translation)

        val threeLineMixed = loadAndProjectLyrics(
            """
            [00:21.853] <00:21.853>覚<00:22.261>醒 <00:22.719>READY <00:23.379>OK <00:23.935>
            [00:21.853]ka ku se i READY OK
            [00:21.853]该觉醒了 Ready，ok？
            """.trimIndent()
        ).lyrics.single()
        assertEquals("覚醒 READY OK", threeLineMixed.text)
        assertEquals("ka ku se i READY OK", threeLineMixed.pronunciation)
        assertEquals("该觉醒了 Ready，ok？", threeLineMixed.translation)

        val goodNight = loadAndProjectLyrics("[00:01.00]おやすみ\n[00:01.00]Good night").lyrics.single()
        assertNull(goodNight.pronunciation)
        assertEquals("Good night", goodNight.translation)

        val meToo = loadAndProjectLyrics("[00:01.00]私も\n[00:01.00]me too").lyrics.single()
        assertNull(meToo.pronunciation)
        assertEquals("me too", meToo.translation)
    }

    @Test
    fun ambiguousInputsPreserveSourceDocumentRecordsTimesAndSafeRoundTripWrite() {
        val cases = listOf(
            "[00:01.00]花火\n[00:01.00]hanabi" to listOf("花火", "hanabi"),
            "[00:01.00]ゴーゴー\n[00:01.00]go go" to listOf("ゴーゴー", "go go"),
            "[00:01.00]ありがとう\n[00:01.00]a ri ga to u" to listOf("ありがとう", "a ri ga to u"),
            "[00:01.00]你好世界\n[00:01.00]Hello world" to listOf("你好世界", "Hello world")
        )
        cases.forEach { (input, expectedTexts) ->
            val source = LyricSource.ExternalFile("/music/ambiguous.lrc", "ambiguous.lrc")
            val loaded = LyricDocumentLoader.load(input, source)!!
            assertEquals(2, loaded.document.lines.size)
            assertEquals(listOf(1000L, 1000L), loaded.document.lines.map { it.effectiveStartMs() })
            assertEquals(expectedTexts, loaded.document.lines.map { it.primary?.fullText() })

            val plan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = loaded,
                    revision = 1L,
                    original = null,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalUnchanged
                )
            )
            assertTrue("Expected Ready for ambiguous input, got $plan", plan is ExportPlan.Ready)
            val reread = LrcDocumentReader.read((plan as ExportPlan.Ready).output.text, source) as LrcReadOutcome.Parsed
            assertEquals(expectedTexts, reread.loaded.document.lines.map { it.primary?.fullText() })
            assertEquals(listOf(1000L, 1000L), reread.loaded.document.lines.map { it.effectiveStartMs() })
        }
    }

    @Test
    fun explicitTransliterationTrackTakesPrecedenceAndKeepsWordTiming() {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(
                DocumentLine(
                    id = "l1",
                    startMs = 1000L,
                    endMs = 2200L,
                    primary = Vocal(
                        id = "v1",
                        startMs = 1000L,
                        endMs = 2200L,
                        units = listOf(TextUnit("花火", startMs = 1000L, endMs = 2200L, hasExplicitTiming = true)),
                        transliterations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                origin = CompanionOrigin.INLINE,
                                parts = listOf(
                                    TrackPart("ha", startMs = 1000L, endMs = 1400L),
                                    TrackPart("na", startMs = 1400L, endMs = 1800L),
                                    TrackPart("bi", startMs = 1800L, endMs = 2200L)
                                )
                            )
                        )
                    )
                ),
                DocumentLine(
                    id = "l2",
                    startMs = 1000L,
                    primary = Vocal(
                        id = "v2",
                        startMs = 1000L,
                        units = listOf(TextUnit("はなび", hasExplicitTiming = false))
                    )
                )
            )
        )

        val projected = projectDocumentForTest(doc)!!
        val line = projected.lyrics.single()
        assertEquals("花火", line.text)
        assertEquals("hanabi", line.pronunciation)
        assertEquals(listOf("ha", "na", "bi"), line.pronunciationTrack!!.parts.map { it.text })
        assertEquals(listOf(1000L, 1400L, 1800L), line.pronunciationTrack!!.parts.map { it.startMs })
        assertEquals("はなび", line.translation)
    }

    @Test
    fun standaloneBackgroundDoesNotCompeteForPrimaryOrInflateTwoLineGroup() {
        val bgBeforeMainDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine(
                    id = "bg-only",
                    startMs = 1000L,
                    primary = null,
                    backgrounds = listOf(Vocal("bg1", startMs = 1000L, units = listOf(TextUnit("Echo"))))
                ),
                DocumentLine(
                    id = "main",
                    startMs = 1000L,
                    primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Main")))
                )
            )
        )
        val singleProjected = projectDocumentForTest(bgBeforeMainDoc)!!.lyrics
        assertEquals(2, singleProjected.size)
        assertEquals("Main", singleProjected[0].text)
        assertTrue(!singleProjected[0].isBackground)
        assertNull(singleProjected[0].translation)
        assertEquals("Echo", singleProjected[1].text)
        assertTrue(singleProjected[1].isBackground)

        val twoLineWithStandaloneBg = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine(
                    id = "bg-only",
                    startMs = 1000L,
                    primary = null,
                    backgrounds = listOf(Vocal("bg1", startMs = 1000L, units = listOf(TextUnit("Echo"))))
                ),
                DocumentLine(
                    id = "main",
                    startMs = 1000L,
                    primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("覚醒")))
                ),
                DocumentLine(
                    id = "companion",
                    startMs = 1000L,
                    primary = Vocal("v2", startMs = 1000L, units = listOf(TextUnit("READY OK")))
                )
            )
        )
        val pairProjected = projectDocumentForTest(twoLineWithStandaloneBg)!!.lyrics
        assertEquals(2, pairProjected.size)
        assertEquals("覚醒", pairProjected[0].text)
        assertNull(pairProjected[0].pronunciation)
        assertEquals("READY OK", pairProjected[0].translation)
        assertTrue(!pairProjected[0].isBackground)
        assertEquals("Echo", pairProjected[1].text)
        assertTrue(pairProjected[1].isBackground)
    }

    @Test
    fun sameTimestampMergeDoesNotSpliceFieldsFromDifferentBackgrounds() {
        val lyrics = loadAndProjectLyrics(
            """
            [00:01]Main
            [bg:Echo]
            [00:01]译文
            [bg:<00:02>Other<00:03>Word<00:04>]
            """.trimIndent()
        ).lyrics
        assertEquals(3, lyrics.size)
        val primary = lyrics.single { !it.isBackground }
        val bgs = lyrics.filter { it.isBackground }
        assertEquals("Main", primary.text)
        assertEquals("译文", primary.translation)
        assertEquals(2, bgs.size)
        assertEquals("Echo", bgs[0].text)
        assertTrue(!bgs[0].hasAuthoredBodyTiming)
        assertEquals(1_000L, bgs[0].timeMs)
        assertNull(bgs[0].sourceEndMs)
        assertEquals("Other Word", bgs[1].text)
    }
}
