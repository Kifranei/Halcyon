package com.ella.music.data.lyrics.ttml

import com.ella.music.data.lyrics.display.projectDocumentToVocals
import com.ella.music.data.lyrics.document.containerEndMs
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File

/** Optional real-file corpus, supplied by the caller without making the source tree depend on it. */
class TtmlCorpusTest {
    @Test fun readProjectExportAndRereadAllSuppliedFiles() {
        val directory = System.getenv("LYRIC_CORPUS_DIR")
        assumeNotNull(directory)
        val files = File(directory!!).walkTopDown().filter { it.extension == "ttml" }.sortedBy { it.name }.toList()
        assertTrue("Corpus must contain TTML files", files.isNotEmpty())
        for (file in files) {
            val document = TtmlReader.read(file.readText())!!.document
            val projected = projectDocumentToVocals(document).lines
            assertEquals(projected.size, projected.map { it.id }.distinct().size)
            val exported = TtmlWriter.write(document)
            val reread = TtmlReader.read(exported)!!.document
            assertEquals(file.name, document.lines.size, reread.lines.size)
            document.lines.zip(reread.lines).forEach { (before, after) ->
                assertEquals(file.name, before.primary?.fullText(), after.primary?.fullText())
                assertEquals(file.name, before.primary?.startMs, after.primary?.startMs)
                assertEquals(file.name, before.primary?.endMs, after.primary?.endMs)
                assertEquals(file.name, before.backgrounds.map { Triple(it.fullText(),it.startMs,it.endMs) },
                    after.backgrounds.map { Triple(it.fullText(),it.startMs,it.endMs) })
            }
            if (file.name == "花火.ttml") {
                val last = document.lines.last()
                assertEquals(234_782L, last.primary!!.endMs)
                assertEquals(254_540L, last.containerEndMs())
                assertTrue(exported.contains("<body dur=\"04:14.540\""))
            }
            if (file.name == "光るなら.ttml") {
                assertEquals(232_300L, document.lines.single { it.sourceXmlId == "line-a3ec05c5-fbaf-4f8e-8f96-da3400042202" }.primary!!.endMs)
                val targetIndex = projected.indexOfFirst { it.originalLineId == "line-a3ec05c5-fbaf-4f8e-8f96-da3400042202" }
                assertTrue("光るなら target vocal must exist", targetIndex >= 0)
                val target = projected[targetIndex]
                assertEquals(224_615L, target.timeMs)
                assertEquals(232_300L, target.endMs)
                assertEquals(228_130L, target.parts.mapNotNull { it.endMs }.maxOrNull())
                val timeline = com.ella.music.data.lyrics.timeline.LyricTimeline(projected)
                assertTrue(targetIndex in timeline.frameAt(230_000L).singing)
            }
            println("${file.name}: ${projected.size} vocals, read/project/export/reread passed")
        }
        println("TTML corpus files=${files.size}")
    }
}
