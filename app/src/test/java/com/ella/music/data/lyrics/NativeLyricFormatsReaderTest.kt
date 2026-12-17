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
}
