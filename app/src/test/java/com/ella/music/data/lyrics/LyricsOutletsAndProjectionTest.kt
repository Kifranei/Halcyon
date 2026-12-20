package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.projectDocumentToLines

import com.ella.music.data.ai.toAiPromptLyrics
import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.document.CompanionKind
import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricAgent
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.RubyPart
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.ui.player.ktvEndMs
import com.ella.music.ui.player.prepareMusicVideoLyrics
import com.ella.music.ui.search.firstMatchingLyricSnippet
import com.ella.music.viewmodel.LyricBlacklistRule
import com.ella.music.web.buildWebLyricsJson
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsOutletsAndProjectionTest {

    private fun sampleMultiBgDocument(): LyricDocument = LyricDocument(
        sourceFormat = LyricFormat.TTML,
        timingKind = LyricTimingKind.WORD,
        fileOffsetMs = 500L,
        agents = listOf(
            LyricAgent(id = "v1", type = "person", name = "Alice"),
            LyricAgent(id = "v2", type = "person", name = "Bob")
        ),
        lines = listOf(
            DocumentLine(
                id = "L1",
                startMs = 2_500L,
                endMs = 6_500L,
                primary = Vocal(
                    id = "V1",
                    agentIds = listOf("v1"),
                    startMs = 2_500L,
                    endMs = 5_000L,
                    units = listOf(
                        TextUnit(
                            text = "花火",
                            startMs = 2_500L,
                            endMs = 3_800L,
                            rubies = listOf(RubyPart("はなび", 2_500L, 3_800L))
                        ),
                        TextUnit(text = "が咲く", startMs = 3_800L, endMs = 5_000L)
                    ),
                    translations = listOf(
                        CompanionTrack(
                            kind = CompanionKind.TRANSLATION,
                            language = "zh-Hans",
                            origin = CompanionOrigin.INLINE,
                            rawText = "烟花绽放"
                        ),
                        CompanionTrack(
                            kind = CompanionKind.TRANSLATION,
                            language = "en",
                            origin = CompanionOrigin.HEADER,
                            rawText = "Fireworks bloom"
                        )
                    )
                ),
                backgrounds = listOf(
                    Vocal(
                        id = "BG1",
                        agentIds = listOf("v2"),
                        startMs = 3_000L,
                        endMs = 4_200L,
                        units = listOf(
                            TextUnit(text = "光", startMs = 3_000L, endMs = 3_600L),
                            TextUnit(text = "る", startMs = 3_600L, endMs = 4_200L)
                        ),
                        translations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLATION,
                                language = "zh-Hans",
                                origin = CompanionOrigin.INLINE,
                                rawText = "闪耀"
                            )
                        ),
                        transliterations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                language = "ja-Latn",
                                origin = CompanionOrigin.INLINE,
                                rawText = "hikaru"
                            )
                        )
                    ),
                    Vocal(
                        id = "BG2",
                        agentIds = listOf("v2"),
                        startMs = 5_200L,
                        endMs = 6_400L,
                        units = listOf(
                            TextUnit(text = "夜", startMs = 5_200L, endMs = 5_800L),
                            TextUnit(text = "空", startMs = 5_800L, endMs = 6_400L)
                        ),
                        translations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLATION,
                                language = "zh-Hans",
                                origin = CompanionOrigin.INLINE,
                                rawText = "夜空之下"
                            )
                        ),
                        transliterations = listOf(
                            CompanionTrack(
                                kind = CompanionKind.TRANSLITERATION,
                                language = "ja-Latn",
                                origin = CompanionOrigin.INLINE,
                                rawText = "yozora"
                            )
                        )
                    )
                )
            )
        )
    )

    @Test
    fun searchScansPrimaryMultiBackgroundsBgPronunciationAndMultiLangCompanions() {
        val doc = sampleMultiBgDocument()
        assertEquals("烟花绽放", doc.firstMatchingLyricSnippet("烟花"))
        assertEquals("Fireworks bloom", doc.firstMatchingLyricSnippet("fireworks"))
        assertEquals("夜空之下", doc.firstMatchingLyricSnippet("夜空之下"))
        assertEquals("yozora", doc.firstMatchingLyricSnippet("yozora"))
        assertEquals("はなび", doc.firstMatchingLyricSnippet("はなび"))
        assertNull(doc.firstMatchingLyricSnippet("不存在的词"))
    }

    @Test
    fun aiPromptPreservesTimestampsRolesMultiBackgroundsAndTranslations() {
        val prompt = sampleMultiBgDocument().toAiPromptLyrics()
        assertTrue(prompt.contains("00:02"))
        assertTrue(prompt.contains("[Alice]"))
        assertTrue(prompt.contains("花火が咲く"))
        assertTrue(prompt.contains("烟花绽放"))
        assertTrue(prompt.contains("Fireworks bloom"))
        val firstBackground = prompt.indexOf("光る")
        val firstTranslation = prompt.indexOf("闪耀")
        val secondBackground = prompt.indexOf("夜空", firstTranslation)
        val secondTranslation = prompt.indexOf("夜空之下")
        assertTrue(firstBackground >= 0)
        assertTrue(firstBackground < firstTranslation)
        assertTrue(firstTranslation < secondBackground)
        assertTrue(secondBackground < secondTranslation)
    }

    @Test
    fun webLyricsJsonPreservesRubyStandaloneBgWordsAndCombinedBgTranslation() {
        val multiBgLines = projectDocumentToLines(sampleMultiBgDocument())
        val multiJson = JSONArray(buildWebLyricsJson(multiBgLines))
        assertEquals(3, multiJson.length())

        val primaryObj = multiJson.getJSONObject(0)
        assertEquals("花火が咲く", primaryObj.getString("text"))
        val primaryWords = primaryObj.getJSONArray("words")
        assertEquals(2, primaryWords.length())
        assertEquals("はなび", primaryWords.getJSONObject(0).getString("ruby"))
        assertFalse(primaryWords.getJSONObject(1).has("ruby"))

        val bg1Obj = multiJson.getJSONObject(1)
        assertEquals("", bg1Obj.getString("text"))
        assertEquals("光る", bg1Obj.getString("backgroundText"))
        assertEquals("闪耀", bg1Obj.getString("translation"))
        assertEquals("hikaru", bg1Obj.getString("pronunciation"))
        assertEquals(2, bg1Obj.getJSONArray("words").length())

        // Single background combined line should expose backgroundTranslation
        val singleBgDoc = sampleMultiBgDocument().copy(
            lines = listOf(
                sampleMultiBgDocument().lines.first().copy(
                    backgrounds = listOf(sampleMultiBgDocument().lines.first().backgrounds.first())
                )
            )
        )
        val singleLines = projectDocumentToVocals(singleBgDoc).lines
        val singleJson = JSONArray(buildWebLyricsJson(singleLines))
        assertEquals(1, singleJson.length())
        val combinedObj = singleJson.getJSONObject(0)
        assertEquals("光る", combinedObj.getString("backgroundText"))
        assertEquals("闪耀", combinedObj.getString("backgroundTranslation"))
    }

    @Test
    fun mvLyricsAppliesOffsetsOnceAndFiltersStandaloneBackgrounds() {
        val loaded = LoadedLyrics(
            document = sampleMultiBgDocument(),
            source = LyricSource.InMemory
        )
        // fileOffsetMs = 500 -> base startMs = 2000; totalOffsetMs = +1000 -> 3000
        val mvLines = prepareMusicVideoLyrics(
            loaded = loaded,
            totalOffsetMs = 1_000L,
            blacklistRules = listOf(LyricBlacklistRule("blocked")),
            hideExtraInfo = true
        )
        assertEquals(1, mvLines.size)
        val line = mvLines.single()
        assertEquals("花火が咲く", line.text)
        assertEquals(3_000L, line.timeMs)
        // Primary vocal explicit end (5000 - 500 + 1000 = 5500)
        assertEquals(5_500L, line.ktvEndMs())
    }

    @Test
    fun projectDocumentToLinesAppliesLrcSameTimestampGroupingOnce() {
        val raw = """
            [offset:100]
            [00:05.00]明日へ
            [00:05.00]あしたへ
            [00:05.00]迈向明天
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        val projected = projectDocumentToLines(loaded!!.document, PlaybackDisplayPreferences())
        assertEquals(1, projected.size)
        assertEquals(4_900L, projected[0].timeMs)
        assertEquals("明日へ", projected[0].text)
        assertEquals("あしたへ", projected[0].pronunciation)
        assertEquals("迈向明天", projected[0].translation)
    }
}
