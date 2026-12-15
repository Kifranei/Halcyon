package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtmlSongwritersTest {
    private val input = """
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line">
          <head><metadata><iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
            <songwriters><songwriter>A &amp; B</songwriter><songwriter>上松範康</songwriter><songwriter>A &amp; B</songwriter></songwriters>
          </iTunesMetadata></metadata></head>
          <body><div><p begin="00:01.000" end="00:02.000">Hello</p></div></body>
        </tt>
    """.trimIndent()

    @Test
    fun orderedCreditsSurviveHeaderAndNormalSave() {
        val loaded = TtmlReader.read(input, LyricSource.ExternalFile("/music/test.ttml", "test.ttml"))!!
        val expected = listOf("A & B", "上松範康", "A & B")
        assertEquals(expected, loaded.document.metadata.songwriters)
        val output = TtmlWriter.write(loaded.document)
        val head = output.substringBefore("</head>")
        assertTrue(head.contains("<songwriters>"))
        assertTrue(head.contains("<songwriter>A &amp; B</songwriter>"))
        assertTrue(head.indexOf("<songwriter>上松範康</songwriter>") > head.indexOf("<songwriter>A &amp; B</songwriter>"))
        assertEquals(expected, TtmlReader.read(output, LyricSource.InMemory)!!.document.metadata.songwriters)

        val edited = loaded.copy(document = loaded.document.copy(metadata = loaded.document.metadata.copy(songwriters = listOf("上松範康", "A & B", "A & B"))))
        assertFalse(LyricDocumentSemantics.areSemanticallyEqual(loaded.document, edited.document))
        val plan = ExportPlanner.planExport(ExportRequest(edited, 1L, loaded.document, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)) as ExportPlan.Ready
        assertEquals(edited.document.metadata.songwriters, TtmlReader.read(plan.output.text, LyricSource.InMemory)!!.document.metadata.songwriters)
    }
}
