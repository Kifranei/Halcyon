package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.plugin.source.PluginJsonParser
import com.ella.music.plugin.source.PluginLyricsPayloadType
import com.ella.music.plugin.source.PluginLyricsRenderFormat
import com.ella.music.plugin.source.PluginLyricsRenderOptions
import com.ella.music.plugin.source.PluginLyricsResult
import com.ella.music.plugin.source.pluginJson
import com.ella.music.plugin.source.toEmbeddedLyricsText
import com.ella.music.plugin.source.toLyricDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginFormatAndWriteGuardTest {

    private val parser = PluginJsonParser(pluginJson)

    @Test
    fun structuredJsonDistinguishesWholeLineStringFromSingleWordArray() {
        val raw = """
            {
              "original": [
                [1000, 3000, "Whole line string"],
                [4000, 5000, [[4000, 5000, "Solo"]]]
              ],
              "translated": [
                [1200, 3000, "整行翻译"],
                [5400, 6000, "1400ms内匹配"]
              ]
            }
        """.trimIndent()
        val result = parser.parseLyrics(raw)!!
        assertFalse(result.original[0].hasExplicitWords)
        assertTrue(result.original[0].words.isEmpty())
        assertTrue(result.original[1].hasExplicitWords)
        assertEquals(1, result.original[1].words.size)

        val doc = result.toLyricDocument()!!
        assertFalse(doc.lines[0].primary!!.hasExplicitWordTiming())
        assertTrue(doc.lines[1].primary!!.hasExplicitWordTiming())
        assertEquals("整行翻译", doc.lines[0].primary!!.translations.single().fullText())
        // 1400ms delta is within 1500ms structured plugin tolerance
        assertEquals("1400ms内匹配", doc.lines[1].primary!!.translations.single().fullText())
    }

    @Test
    fun bracketWordLrcExportsAndRoundTripsCleanly() {
        val raw = """
            {
              "original": [
                [1000, 2500, [[1000, 1500, "Hello "], [1500, 2500, "world"]]]
              ],
              "translated": [
                [1000, 2500, "你好"]
              ]
            }
        """.trimIndent()
        val result = parser.parseLyrics(raw)!!
        val wordLrc = result.toEmbeddedLyricsText(
            PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.WORD_LRC)
        )
        assertTrue(wordLrc.contains("[00:01.00]Hello [00:01.50]world[00:02.50]"))
        assertTrue(wordLrc.contains("[00:01.00]你好"))

        val reread = LyricDocumentLoader.load(wordLrc, LyricSource.Online("plugin"))!!
        val projected = projectDocumentToLines(reread.document, PlaybackDisplayPreferences()).single()
        assertEquals("Hello world", projected.text)
        assertEquals(2, projected.words.size)
        assertEquals("你好", projected.translation)
    }

    @Test
    fun stripCreditHeadersKeepsOffsetAndLanguage() {
        val raw = """
            [ti:Song]
            [ar:Artist]
            [by:Someone]
            [offset:250]
            [language:ja]
            [00:01.00]Line
        """.trimIndent()
        val stripped = DocumentFormatWriters.stripCreditMetadataHeaders(raw)
        assertFalse(stripped.contains("[ti:"))
        assertFalse(stripped.contains("[ar:"))
        assertFalse(stripped.contains("[by:"))
        assertTrue(stripped.contains("[offset:250]"))
        assertTrue(stripped.contains("[language:ja]"))
        assertTrue(stripped.contains("[00:01.00]Line"))
    }

    @Test
    fun disablingRomanizationNeverStripsRubyFromTtml() {
        val rubyTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000">
                  <span tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                  <span ttm:role="x-roman">hanabi</span>
                  <span ttm:role="x-translation">烟火</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = emptyList(),
            translated = null,
            romanization = null,
            payloadType = PluginLyricsPayloadType.RAW_TTML,
            rawTtml = rubyTtml
        )
        val rendered = result.toEmbeddedLyricsText(
            PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = true,
                includeRomanization = false
            )
        )
        val reread = LyricDocumentLoader.load(rendered, LyricSource.Online("plugin"))!!.document
        val primary = reread.lines.single().primary!!
        assertTrue("Ruby must be preserved when romanization is toggled off", primary.hasRuby())
        assertTrue("Transliteration should be omitted", primary.transliterations.isEmpty())
        assertEquals("烟火", primary.translations.single().fullText())
    }

    @Test
    fun writeGuardDetectsConversionLossExistingContentEditedErrorAndExternalConflict() {
        val rubyTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="00:00:01.000" end="00:00:03.000">
                  <span tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = emptyList(),
            translated = null,
            romanization = null,
            payloadType = PluginLyricsPayloadType.RAW_TTML,
            rawTtml = rubyTtml
        )

        // 1. Converting Ruby TTML to LRC sidecar triggers conversion loss confirmation even on empty target
        val lossOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "hanabi.lrc"),
            previewText = rubyTtml,
            previewEdited = false,
            result = result,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML),
            inspection = PluginWriteInspection(targetHasExistingContent = false, targetDigest = "")
        ) as PluginWritePrepareOutcome.Planned
        assertTrue(lossOutcome.plan.requiresConfirmation)
        assertFalse(lossOutcome.plan.impactSummary.isEmpty())

        // 2. Writing TTML to existing TTMLLYRIC tag triggers overwrite confirmation & binds target digest
        val existingDigest = PluginLyricsWriteGuard.digestOf("old-ttml")
        val overwriteOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.EmbeddedTtmlTag,
            previewText = rubyTtml,
            previewEdited = false,
            result = result,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML),
            inspection = PluginWriteInspection(targetHasExistingContent = true, targetDigest = existingDigest)
        ) as PluginWritePrepareOutcome.Planned
        assertTrue(overwriteOutcome.plan.requiresConfirmation)
        assertTrue(overwriteOutcome.plan.targetHasExistingContent)
        assertTrue(PluginLyricsWriteGuard.verifyBeforeCommit(overwriteOutcome.plan, 42L, "/music/hanabi.flac", existingDigest))
        // External modification conflict blocks commit!
        assertFalse(
            PluginLyricsWriteGuard.verifyBeforeCommit(
                overwriteOutcome.plan,
                42L,
                "/music/hanabi.flac",
                PluginLyricsWriteGuard.digestOf("changed-externally")
            )
        )

        // 3. Edited blank draft or unparseable cross-format draft stops without falling back to result
        val emptyEdited = PluginLyricsWriteGuard.prepareWritePlan(
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "hanabi.ttml"),
            previewText = "   ",
            previewEdited = true,
            result = result,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC),
            inspection = PluginWriteInspection(false, "")
        )
        assertEquals(PluginWritePrepareOutcome.EmptyOrConvertFailed, emptyEdited)

        val brokenCrossFormatEdited = PluginLyricsWriteGuard.prepareWritePlan(
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "hanabi.ttml"),
            previewText = "not valid timed lyrics at all",
            previewEdited = true,
            result = result,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC),
            inspection = PluginWriteInspection(false, "")
        )
        assertEquals(PluginWritePrepareOutcome.EmptyOrConvertFailed, brokenCrossFormatEdited)
    }
}
