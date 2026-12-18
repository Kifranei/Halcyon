package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.edit.OverwriteRisk
import com.ella.music.data.lyrics.edit.hasExternalExtensionMismatch
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.repository.parseKuwoJsonToLoadedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.edit.LyricEditCoordinator
import com.ella.music.data.lyrics.edit.LyricEditSession
import com.ella.music.data.lyrics.edit.LyricEditStorage
import com.ella.music.data.lyrics.edit.OriginalSnapshot
import com.ella.music.data.lyrics.edit.SaveDecision
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetResult
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
import com.ella.music.data.lyrics.edit.toWriteTargetIdentity
import com.ella.music.data.lyrics.edit.verifyTargetSnapshot
import com.ella.music.data.lyrics.export.PreparedOutput
import com.ella.music.data.lyrics.formats.KrcDocumentReader
import com.ella.music.data.lyrics.formats.LyricifyDocumentReader
import com.ella.music.data.lyrics.formats.QrcDocumentReader
import com.ella.music.data.lyrics.formats.YrcDocumentReader
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsPayloadType
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import com.ella.music.viewmodel.toLyricFormat
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull

class NativeLyricFormatsReaderTest {

    @Test
    fun qrcPreservesLiteralParensSpacesTrailingPunctOffsetAndSeparateLineEnd() {
        val raw = """
            [ti:Sample]
            [offset:200]
            [1000,3000](oh) Hello (1000,500)world(1500,600)!
            [5000,1000]Solo(5000,900)
            [6000,500]Overflow(6000,800)
        """.trimIndent()

        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        val doc = loaded!!.document
        assertEquals(LyricFormat.QRC, doc.sourceFormat)
        assertEquals(LyricTimingKind.WORD, doc.timingKind)
        assertEquals(200L, doc.fileOffsetMs)
        assertEquals("Sample", doc.metadata.title)
        assertEquals(3, doc.lines.size)

        val l0 = doc.lines[0]
        assertEquals(1_000L, l0.startMs)
        assertEquals(4_000L, l0.endMs) // line end (4000) distinct from last word end (2100)
        val units0 = l0.primary!!.units
        assertEquals(3, units0.size)
        assertEquals("(oh) Hello ", units0[0].text)
        assertEquals(1_000L, units0[0].startMs)
        assertEquals(1_500L, units0[0].endMs)
        assertEquals("world", units0[1].text)
        assertEquals(1_500L, units0[1].startMs)
        assertEquals(2_100L, units0[1].endMs)
        assertEquals("!", units0[2].text)
        assertFalse(units0[2].hasExplicitTiming)

        // Single explicitly timed word retains word timing
        val l1 = doc.lines[1]
        assertEquals(1, l1.primary!!.units.size)
        assertTrue(l1.primary!!.units[0].hasExplicitTiming)

        // Overflow recorded as ReadFinding
        assertTrue(loaded.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE })

        // Display projection subtracts fileOffsetMs once
        val projected = projectDocumentToLines(doc)
        assertEquals(800L, projected[0].timeMs)
        assertEquals(3_800L, projected[0].endMs)
    }

    @Test
    fun krcAddsRelativeTimeOnceAlignsCompanionsBySourceIndexAndIgnoresLiteralParens() {
        val langJson = """
            {"content":[
              {"type":1,"lyricContent":[["第一行译文"],[""],["第三行译文"]]},
              {"type":0,"lyricContent":[[["ni"],["hao"]],[],[["shi"],["jie"]]]}
            ]}
        """.trimIndent()
        val encoded = Base64.getEncoder().encodeToString(langJson.toByteArray(Charsets.UTF_8))
        val raw = """
            [language:$encoded]
            [1000,1500]<0,400,0>你<400,600,0>好(100,200)
            [3000,500]
            [4000,1200]<100,300,0>世<400,500,0>界
        """.trimIndent()

        assertEquals(LyricFormat.KRC, LyricFormatDispatcher.detect(raw))
        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        val doc = loaded!!.document
        assertEquals(LyricFormat.KRC, doc.sourceFormat)
        assertEquals(2, doc.lines.size)

        val l0 = doc.lines[0]
        assertEquals("你好(100,200)", l0.primary!!.fullText())
        assertEquals(1_000L, l0.primary!!.units[0].startMs)
        assertEquals(1_400L, l0.primary!!.units[0].endMs)
        assertEquals(1_400L, l0.primary!!.units[1].startMs)
        assertEquals(2_000L, l0.primary!!.units[1].endMs)
        assertEquals("第一行译文", l0.primary!!.translations.single().fullText())
        assertEquals("ni hao", l0.primary!!.transliterations.single().fullText())
        assertEquals(2, l0.primary!!.transliterations.single().parts.size)

        // Third source line (index 2, after blank [3000,500] at index 1) gets index-2 companions
        val l1 = doc.lines[1]
        assertEquals(4_100L, l1.primary!!.units[0].startMs)
        assertEquals("第三行译文", l1.primary!!.translations.single().fullText())
        assertEquals("shi jie", l1.primary!!.transliterations.single().fullText())
    }

    @Test
    fun krcCorruptLanguageHeaderRecordsFindingAndStillParsesLyrics() {
        val raw = """
            [language:!!!not-valid-base64!!!]
            [1000,1000]<0,500,0>Hello
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        assertEquals(1, loaded!!.document.lines.size)
        assertTrue(loaded.findings.any { it.code == ReadFindingCode.PARSE_ERROR })
    }

    @Test
    fun yrcDispatchesWhenFirstLineUntimedAndPreservesMixedLinesAndLatinSpaces() {
        val raw = """
            {"t":0,"c":[{"tx":"作词: Test"}]}
            [0,2000]Intro line
            [2000,2000](2000,500,0)Hello (2500,700,0)world
        """.trimIndent()

        assertEquals(LyricFormat.YRC, LyricFormatDispatcher.detect(raw))
        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        val doc = loaded!!.document
        assertEquals(LyricFormat.YRC, doc.sourceFormat)
        assertEquals(2, doc.lines.size)
        assertFalse(doc.lines[0].primary!!.hasExplicitWordTiming())
        assertEquals("Intro line", doc.lines[0].primary!!.fullText())

        assertTrue(doc.lines[1].primary!!.hasExplicitWordTiming())
        assertEquals("Hello world", doc.lines[1].primary!!.fullText())
        assertEquals("Hello ", doc.lines[1].primary!!.units[0].text)
        assertEquals("world", doc.lines[1].primary!!.units[1].text)
    }

    @Test
    fun lyricifyPreservesAgentsAndMultipleBackgroundsWithoutDroppingSecond() {
        val raw = """
            [1]Main(1000,500) line(1500,500)
            [6]First(1200,400) bg(1600,400)
            [8]Second(2100,400) bg(2500,400)
        """.trimIndent()

        assertEquals(LyricFormat.LYRICIFY, LyricFormatDispatcher.detect(raw))
        val loaded = LyricDocumentLoader.load(raw, LyricSource.InMemory)
        assertNotNull(loaded)
        val doc = loaded!!.document
        assertEquals(LyricFormat.LYRICIFY, doc.sourceFormat)
        assertEquals(3, doc.lines.size)

        val projected = projectDocumentToLines(doc)
        assertEquals(3, projected.size)
        assertEquals("Main line", projected[0].text)
        assertEquals("First bg", projected[1].backgroundText)
        assertEquals("Second bg", projected[2].backgroundText)
        assertEquals("v2", projected[2].agent)
    }

    @Test
    fun kuwoJsonConstructsLyricDocumentDirectly() {
        val json = """
            {"data":{"lrclist":[
              {"time":"1.5","lineLyric":"First line"},
              {"time":"4.25","lineLyric":"Second line"}
            ]}}
        """.trimIndent()
        val loaded = parseKuwoJsonToLoadedLyrics(json, LyricSource.Online("kw", "123"))
        assertNotNull(loaded)
        assertEquals(LyricFormat.LRC, loaded!!.document.sourceFormat)
        assertEquals(2, loaded.document.lines.size)
        assertEquals(1_500L, loaded.document.lines[0].startMs)
        assertEquals("First line", loaded.document.lines[0].primary!!.fullText())
        assertEquals(4_250L, loaded.document.lines[1].startMs)
    }

    @Test
    fun externalExtensionMismatchFlagsTtmlIntoLrcFile() {
        val lrcSource = LyricSource.ExternalFile(path = "/music/song.lrc", displayName = "song.lrc")
        val ttmlSource = LyricSource.ExternalFile(path = "/music/song.ttml", displayName = "song.ttml")

        assertTrue(hasExternalExtensionMismatch(lrcSource, ExportFormat.TTML))
        assertFalse(hasExternalExtensionMismatch(ttmlSource, ExportFormat.TTML))
        assertFalse(hasExternalExtensionMismatch(lrcSource, ExportFormat.LRC))
        assertTrue(hasExternalExtensionMismatch(ttmlSource, ExportFormat.LRC))
        assertEquals("EXTERNAL_EXTENSION_MISMATCH", OverwriteRisk.EXTERNAL_EXTENSION_MISMATCH.name)
    }

    private val testSource = LyricSource.InMemory

    private fun assertDocumentsEquivalent(expected: LyricDocument, actual: LyricDocument) {
        assertEquals(expected.sourceFormat, actual.sourceFormat)
        assertEquals(expected.fileOffsetMs, actual.fileOffsetMs)
        assertEquals(expected.agents, actual.agents)
        assertEquals(expected.lines.size, actual.lines.size)
        expected.lines.zip(actual.lines).forEach { (eLine, aLine) ->
            assertEquals(eLine.startMs, aLine.startMs)
            assertEquals(eLine.endMs, aLine.endMs)
            assertEquals(eLine.primary?.agentIds, aLine.primary?.agentIds)
            assertEquals(eLine.primary?.fullText(), aLine.primary?.fullText())
            assertEquals(eLine.primary?.units, aLine.primary?.units)
            assertEquals(eLine.primary?.translations, aLine.primary?.translations)
            assertEquals(eLine.primary?.transliterations, aLine.primary?.transliterations)
            assertEquals(eLine.backgrounds.size, aLine.backgrounds.size)
            eLine.backgrounds.zip(aLine.backgrounds).forEach { (eBg, aBg) ->
                assertEquals(eBg.agentIds, aBg.agentIds)
                assertEquals(eBg.fullText(), aBg.fullText())
                assertEquals(eBg.units, aBg.units)
            }
        }
    }

    @Test
    fun qrcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[1000,1000]FIRST(1000,1000)\n[2500,1200]SECOND(2500,1200)"
        val offsetFirst = "[offset:150]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            assertEquals(1000L, loaderBom.document.lines[0].primary?.units?.single()?.startMs)
            assertEquals(2000L, loaderBom.document.lines[0].primary?.units?.single()?.endMs)

            val directNoBom = QrcDocumentReader.read(raw, testSource)!!
            val directBom = QrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(150L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun krcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricOffsetAndLanguageFirstLines() {
        val langJson = """{"content":[{"type":1,"lyricContent":[["第一句"],["第二句"]]}]}"""
        val langHeader = "[language:${Base64.getEncoder().encodeToString(langJson.toByteArray(Charsets.UTF_8))}]"
        val body = "[1000,1000]<0,1000,0>FIRST\n[2500,1200]<0,1200,0>SECOND"

        val lyricFirst = "$body\n$langHeader"
        val offsetFirst = "[offset:-200]\n$body\n$langHeader"
        val languageFirst = "$langHeader\n$body"

        for (raw in listOf(lyricFirst, offsetFirst, languageFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            val firstTr = loaderBom.document.lines[0].primary?.translations?.firstOrNull()?.fullText()
            assertEquals("第一句", firstTr)

            val directNoBom = KrcDocumentReader.read(raw, testSource)!!
            val directBom = KrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(-200L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun yrcWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[1000,1000](1000,1000,0)FIRST\n[2500,1200](2500,1200,0)SECOND"
        val offsetFirst = "[offset:300]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())

            val directNoBom = YrcDocumentReader.read(raw, testSource)!!
            val directBom = YrcDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(300L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun lyricifyWithAndWithoutUtf8BomProducesIdenticalDocumentForLyricAndOffsetFirstLines() {
        val lyricFirst = "[0]FIRST(1000,1000)\n[2]SECOND(2500,1200)"
        val offsetFirst = "[offset:75]\n$lyricFirst"

        for (raw in listOf(lyricFirst, offsetFirst)) {
            val bomRaw = "\uFEFF$raw"
            val loaderNoBom = LyricDocumentLoader.load(raw, testSource)!!
            val loaderBom = LyricDocumentLoader.load(bomRaw, testSource)!!
            assertDocumentsEquivalent(loaderNoBom.document, loaderBom.document)
            assertEquals(2, loaderBom.document.lines.size)
            assertEquals("FIRST", loaderBom.document.lines[0].primary?.fullText())
            assertEquals(listOf("v1"), loaderBom.document.lines[0].primary?.agentIds)
            assertEquals("SECOND", loaderBom.document.lines[1].primary?.fullText())
            assertEquals(listOf("v2"), loaderBom.document.lines[1].primary?.agentIds)

            val directNoBom = LyricifyDocumentReader.read(raw, testSource)!!
            val directBom = LyricifyDocumentReader.read(bomRaw, testSource)!!
            assertDocumentsEquivalent(directNoBom.document, directBom.document)
        }
        assertEquals(75L, LyricDocumentLoader.load("\uFEFF$offsetFirst", testSource)!!.document.fileOffsetMs)
    }

    @Test
    fun bomBeforeHtmlWrapperAndPlainTextFallbackAreStrippedCleanly() {
        val wrapped = "\uFEFF<html><body>[00:01.00]A<br>[00:02.00]B</body></html>"
        val loaded = LyricDocumentLoader.load(wrapped, testSource)!!
        assertEquals(listOf("A", "B"), loaded.document.lines.map { it.primary?.fullText() })

        val plain = LyricDocumentLoader.loadPlainTextFallback("\uFEFFHello\nWorld", testSource)!!
        assertEquals(listOf("Hello", "World"), plain.document.lines.map { it.primary?.fullText() })
    }
}
