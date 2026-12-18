package com.ella.music.data.lyrics.export

import com.ella.music.data.lyrics.document.CompanionTrack
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * Test-only comparison of the expected target document with the actual writer output.
 * Callers supply the expected retained content explicitly for lossy conversions. This helper
 * does not call a writer to derive expectations or use display grouping to recover lost text.
 */
internal object LyricExportRoundTripVerifier {
    fun assertMatches(expected: LyricDocument, output: FormatWriteResult) {
        val actual = when (output.format) {
            ExportFormat.TTML -> TtmlReader.read(output.text)?.document
            else -> (LrcDocumentReader.read(output.text) as? LrcReadOutcome.Parsed)?.loaded?.document
        }
        assertNotNull("Generated ${output.format} must parse", actual)
        actual!!
        assertEquals("file offset", expected.fileOffsetMs, actual.fileOffsetMs)
        assertEquals("title", expected.metadata.title, actual.metadata.title)
        assertEquals("artist", expected.metadata.artist, actual.metadata.artist)
        assertEquals("album", expected.metadata.album, actual.metadata.album)
        assertEquals("songwriters", expected.metadata.songwriters, actual.metadata.songwriters)
        assertEquals("line count (including duplicates and placeholders)", expected.lines.size, actual.lines.size)
        expected.lines.zip(actual.lines).forEachIndexed { index, (e, a) ->
            assertEquals("line $index start", e.startMs, a.startMs)
            assertEquals("line $index end", e.endMs, a.endMs)
            assertEquals("line $index primary", vocal(e.primary), vocal(a.primary))
            assertEquals("line $index backgrounds in source order", e.backgrounds.map(::vocal), a.backgrounds.map(::vocal))
        }
    }

    private fun vocal(value: Vocal?): List<Any?>? = value?.let { v ->
        listOf(
            v.fullText().trim(), v.agentIds, v.startMs, v.endMs,
            v.units.filter { !it.isLineBreak && it.text.isNotBlank() && it.hasExplicitTiming }
                .map { listOf(it.text, it.startMs, it.endMs) },
            v.units.filter { it.rubies.isNotEmpty() }.map { listOf(it.text, it.rubies) },
            tracks(v.translations), tracks(v.transliterations)
        )
    }

    private fun tracks(values: List<CompanionTrack>): List<List<Any?>> = values.map { t ->
        listOf(t.kind, t.language, t.type.takeIf { t.origin == com.ella.music.data.lyrics.document.CompanionOrigin.HEADER },
            t.fullText().trim(), t.parts.filter { it.startMs != null || it.endMs != null })
    }.sortedBy { it.toString() }

    fun xml(text: String): Document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(InputSource(StringReader(text)))

    fun elements(document: Document, name: String): List<Element> =
        document.getElementsByTagNameNS("http://www.w3.org/ns/ttml", name).let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
        }

    /** Mutate XML nodes rather than depending on serializer attribute order or exact tags. */
    fun mutateXml(text: String, mutate: (Document) -> Unit): String {
        val document = xml(text)
        mutate(document)
        return StringWriter().also { result ->
            TransformerFactory.newInstance().newTransformer().transform(DOMSource(document), StreamResult(result))
        }.toString()
    }
}
