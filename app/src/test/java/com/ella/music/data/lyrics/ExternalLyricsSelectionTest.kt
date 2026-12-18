package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.metadata.AudioTagInfo
import com.ella.music.data.metadata.EmbeddedLyricOrigin
import com.ella.music.data.metadata.Mp4StppLyricsReader
import com.ella.music.data.metadata.TtmlContentValidator
import com.ella.music.data.metadata.resolveEmbeddedLyrics
import com.ella.music.data.model.shiftedBy
import com.ella.music.data.repository.embeddedLyricsSelection
import com.ella.music.data.repository.findExternalLyricCandidatesByFormat
import com.ella.music.data.repository.matchingWebDavLyrics
import com.ella.music.data.repository.selectPlayableExternalFileLyrics
import com.ella.music.data.webdav.WebDavItem
import com.ella.music.viewmodel.LyricBlacklistRule
import com.ella.music.viewmodel.filterBlacklistedLyricLines
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalLyricsSelectionTest {

    @Test
    fun secondValidBackgroundPlaysAndAllUnplayableCandidatesRejectAcrossExternalEmbeddedAndOnline() {
        val playableLrc = """
            [00:01.00]♪
            [bg:♪]
            [bg:Echo]
        """.trimIndent()
        val playableTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:01.000" end="00:03.000">♪<span ttm:role="x-bg">(♪)</span><span ttm:role="x-bg">(Echo)</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        // External, Embedded, Online all play "Echo"
        listOf(
            LyricDocumentLoader.load(playableLrc, LyricSource.ExternalFile("/music/bg.lrc", "bg.lrc"))!!,
            LyricDocumentLoader.load(playableTtml, LyricSource.ExternalFile("/music/bg.ttml", "bg.ttml"))!!,
            LyricDocumentLoader.load(
                resolveEmbeddedLyrics(mapOf("LYRICS" to listOf(playableLrc)), playableLrc).lyrics!!,
                LyricSource.EmbeddedTag("/music/bg.flac", "LYRICS", 0, isDedicatedTtmlKey = false)
            )!!,
            LyricDocumentLoader.load(
                resolveEmbeddedLyrics(mapOf("TTMLLYRICS" to listOf(playableTtml)), null).ttmlLyrics!!,
                LyricSource.EmbeddedTag("/music/bg.flac", "TTMLLYRICS", 0, isDedicatedTtmlKey = true)
            )!!,
            LyricDocumentLoader.loadOnlineWithCompanions(playableLrc, null, null, LyricSource.Online("kw", "1"))!!,
            LyricDocumentLoader.loadOnlineWithCompanions(playableTtml, null, null, LyricSource.Online("am", "2"))!!
        ).forEach { loaded ->
            assertTrue(loaded.document.isPlayable())
            val legacy = projectDocumentForTest(loaded.document)
            assertNotNull(legacy)
            assertEquals("Echo", legacy!!.lyrics.single().backgroundText)
        }

        // All-unplayable candidates reject / fall back without producing empty playable success
        val unplayableLrc = """
            [00:01.00]♪
            [bg:♪]
            [bg:(♪)]
        """.trimIndent()
        val unplayableTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:01.000" end="00:03.000">♪<span ttm:role="x-bg">(♪)</span><span ttm:role="x-bg">(♪)</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        assertFalse(TtmlContentValidator.isValidTtmlLyrics(unplayableTtml))
        assertFalse(LyricDocumentLoader.load(unplayableLrc, LyricSource.InMemory)!!.document.isPlayable())
        assertNull(projectDocumentForTest(LyricDocumentLoader.load(unplayableLrc, LyricSource.InMemory)!!.document))
        assertFalse(LyricDocumentLoader.load(unplayableTtml, LyricSource.InMemory)!!.document.isPlayable())
        assertNull(projectDocumentForTest(LyricDocumentLoader.load(unplayableTtml, LyricSource.InMemory)!!.document))

        // Embedded fallback: unplayable dedicated TTML falls back to valid standard TTML;
        // when all embedded TTML candidates are unplayable, resolveEmbeddedLyrics yields null.
        val embeddedFallback = resolveEmbeddedLyrics(
            rawProperties = mapOf(
                "TTMLLYRICS" to listOf(unplayableTtml),
                "LYRICS" to listOf(playableTtml)
            ),
            standardLyrics = playableTtml
        )
        assertEquals(playableTtml, embeddedFallback.ttmlLyrics)

        val embeddedAllUnplayable = resolveEmbeddedLyrics(
            rawProperties = mapOf(
                "TTMLLYRICS" to listOf(unplayableTtml),
                "LYRICS" to listOf(unplayableTtml)
            ),
            standardLyrics = unplayableTtml
        )
        assertNull(embeddedAllUnplayable.ttmlLyrics)
        assertNull(embeddedAllUnplayable.ttmlSelection)

        // Online loading rejects all-unplayable LRC/TTML and header-tag-only LRC when ignoreHeaderTags=true
        assertNull(LyricDocumentLoader.loadOnlineWithCompanions(unplayableLrc, null, null, LyricSource.Online("kw", "3")))
        assertNull(LyricDocumentLoader.loadOnlineWithCompanions(unplayableTtml, null, null, LyricSource.Online("kw", "4")))
        assertNull(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = "[00:01.00][kana:foo] bar",
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("kw", "5"),
                ignoreHeaderTags = true
            )
        )
    }

    @Test
    fun unplayableSameBasenameLrcDoesNotBlockPlayableElrcCandidate() {
        val tempDir = java.nio.file.Files.createTempDirectory("lyrics-external-fallback").toFile()
        try {
            val songFile = File(tempDir, "a.mp3")
            val lrcFile = File(tempDir, "a.lrc").apply {
                writeText("[00:01]♪", StandardCharsets.UTF_8)
            }
            val elrcFile = File(tempDir, "a.elrc").apply {
                writeText("[00:01]Hello", StandardCharsets.UTF_8)
            }

            File(tempDir, "a live.lrc").writeText("[00:01]Other song")
            File(tempDir, "a live.ttml").writeText("""<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="1s">Other</p></body></tt>""")
            val candidates = findExternalLyricCandidatesByFormat(songFile.absolutePath, preferTtml = false).toList()
            assertFalse(findExternalLyricCandidatesByFormat(songFile.absolutePath, preferTtml = true).any())
            assertEquals(listOf("a.lrc", "a.elrc"), candidates.map { it.displayName })
            assertEquals(listOf(lrcFile.absolutePath, elrcFile.absolutePath), candidates.map { it.path })

            val selected = selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false)
            assertNotNull(selected)
            val externalSource = selected!!.source as LyricSource.ExternalFile
            assertEquals(elrcFile.absolutePath, externalSource.path)
            assertEquals("a.elrc", externalSource.displayName)
            val projected = projectDocumentForTest(selected.document)!!
            assertEquals("Hello", projected.lyrics.single().text)

            lrcFile.writeText("[00:01]First")
            val first = selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false)!!
            assertEquals("a.lrc", (first.source as LyricSource.ExternalFile).displayName)
            lrcFile.delete()
            elrcFile.delete()
            assertNull(selectPlayableExternalFileLyrics(songFile.absolutePath, preferTtml = false))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun webDavSidecarsMatchWholeNamesInFormatOrder() {
        val entries = listOf("Love Story.lrc", "Love Story Live.ttml", "Love.elrc", "Love.LRC", "Love.ttml")
            .map { WebDavItem(it, "https://example.org/$it", isDirectory = false) }
        fun matches(audio: String, ttml: Boolean) =
            matchingWebDavLyrics(entries, audio, ttml).map { it.name }.toList()
        assertEquals(listOf("Love.LRC", "Love.elrc"), matches("Love.flac", false))
        assertEquals(listOf("Love.ttml"), matches("Love.flac", true))
        assertEquals(emptyList<String>(), matches("Love Story.flac", true))
        assertEquals(emptyList<String>(), matches("Love Live.flac", false))
    }
}
