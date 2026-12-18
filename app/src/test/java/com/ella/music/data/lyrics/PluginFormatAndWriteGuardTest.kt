package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.display.PlaybackDisplayPreferences
import com.ella.music.data.lyrics.display.projectDocumentToLines
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.edit.TargetInspectionResult
import com.ella.music.data.lyrics.edit.TargetVerificationOutcome
import com.ella.music.data.lyrics.edit.WriteIntent
import com.ella.music.data.lyrics.edit.WriteTargetIdentity
import com.ella.music.data.lyrics.edit.WriteTargetSnapshot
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
import org.junit.Assert.assertTrue
import org.junit.Test
import com.ella.music.R
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.model.Song
import com.ella.music.plugin.source.PluginLyricsLine
import com.ella.music.plugin.source.PluginLyricsWord
import com.ella.music.plugin.source.PluginSearchHit
import com.ella.music.plugin.source.PluginSongSearchResult
import com.ella.music.ui.components.LyricExportLossFormatter
import com.ella.music.viewmodel.PluginLyricsMatchSessionStore
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull

class PluginFormatAndWriteGuardTest {
    private val testSource = LyricSource.Online("test")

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
    fun writeGuardDetectsConversionLossExistingContentUnreadableTargetAndExternalConflict() {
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
        val candidate = PluginCandidateDocument(
            candidateKey = "hanabi",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )

        // 1. Converting Ruby TTML to LRC sidecar triggers conversion loss confirmation even on empty target
        val lossOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "hanabi.lrc"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/hanabi.lrc"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned
        assertTrue(lossOutcome.plan.requiresConfirmation)
        assertFalse(lossOutcome.plan.impactSummary.isEmpty())

        // 2. Unreadable target blocks overwrite immediately
        val unreadableOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.EmbeddedTtmlTag,
            candidate = candidate,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.AudioTag("/music/hanabi.flac", "TTMLLYRIC"),
                intent = WriteIntent.OVERWRITE,
                inspection = TargetInspectionResult.Unreadable("read failed")
            )
        )
        assertTrue(unreadableOutcome is PluginWritePrepareOutcome.TargetUnreadable)

        // 3. Writing TTML to existing TTMLLYRIC tag triggers overwrite confirmation & binds target digest
        val existingDigest = PluginLyricsWriteGuard.digestOf("old-ttml")
        val existingSnapshot = WriteTargetSnapshot(
            target = WriteTargetIdentity.AudioTag("/music/hanabi.flac", "TTMLLYRIC"),
            intent = WriteIntent.OVERWRITE,
            inspection = TargetInspectionResult.Occupied(existingDigest)
        )
        val ttmlOptions = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.TTML)
        val overwriteOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.EmbeddedTtmlTag,
            candidate = candidate,
            options = ttmlOptions,
            targetSnapshot = existingSnapshot
        ) as PluginWritePrepareOutcome.Planned
        assertTrue(overwriteOutcome.plan.requiresConfirmation)
        assertTrue(overwriteOutcome.plan.targetHasExistingContent)
        assertEquals(
            TargetVerificationOutcome.ALLOW_OVERWRITE,
            PluginLyricsWriteGuard.verifyBeforeCommit(
                plan = overwriteOutcome.plan,
                currentSessionId = "s-1",
                currentSongId = 42L,
                currentSongPath = "/music/hanabi.flac",
                currentCandidateKey = candidate.candidateKey,
                currentDocumentVersion = candidate.version,
                currentOptions = ttmlOptions,
                currentTargetSnapshot = existingSnapshot
            )
        )
        // External modification conflict blocks commit
        assertEquals(
            TargetVerificationOutcome.CONFLICT,
            PluginLyricsWriteGuard.verifyBeforeCommit(
                plan = overwriteOutcome.plan,
                currentSessionId = "s-1",
                currentSongId = 42L,
                currentSongPath = "/music/hanabi.flac",
                currentCandidateKey = candidate.candidateKey,
                currentDocumentVersion = candidate.version,
                currentOptions = ttmlOptions,
                currentTargetSnapshot = existingSnapshot.copy(
                    inspection = TargetInspectionResult.Occupied(PluginLyricsWriteGuard.digestOf("changed-externally"))
                )
            )
        )
        // Candidate version drift blocks commit
        assertEquals(
            TargetVerificationOutcome.CONFLICT,
            PluginLyricsWriteGuard.verifyBeforeCommit(
                plan = overwriteOutcome.plan,
                currentSessionId = "s-1",
                currentSongId = 42L,
                currentSongPath = "/music/hanabi.flac",
                currentCandidateKey = candidate.candidateKey,
                currentDocumentVersion = candidate.version + 1,
                currentOptions = ttmlOptions,
                currentTargetSnapshot = existingSnapshot
            )
        )

        // 4. Empty edited document triggers NeedsEdit validation failure
        val emptyEdited = candidate.copy(
            confirmedDocument = LyricDocument(sourceFormat = LyricFormat.TTML),
            version = 1L
        )
        val emptyOutcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 42L,
            songPath = "/music/hanabi.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "hanabi.ttml"),
            candidate = emptyEdited,
            options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/hanabi.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        )
        assertTrue(emptyOutcome is PluginWritePrepareOutcome.NeedsEdit)
    }

    @Test
    fun threeSameTimestampLrcLinesStayThreeIndependentTtmlParagraphsEvenWithoutTranslation() {
        val raw = """
            [00:01.00]First
            [00:01.00]Second
            [00:01.00]Third
            [00:05.00]Last
        """.trimIndent()
        val doc = LyricDocumentLoader.load(raw, testSource)!!.document
        assertEquals(4, doc.lines.size)

        val ttml = LyricsSidecarConverter.documentToTtml(doc)
        assertTrue(LyricsSidecarConverter.looksLikeTtml(ttml))
        val reread = LyricDocumentLoader.load(ttml, testSource)!!.document
        assertEquals(4, reread.lines.size)
        assertEquals(listOf("First", "Second", "Third", "Last"), reread.lines.map { it.primary!!.fullText() })
        assertEquals(listOf(1_000L, 1_000L, 1_000L, 5_000L), reread.lines.map { it.startMs })
        assertTrue(reread.lines.all { it.primary!!.translations.isEmpty() })

        // Turning off includeTranslation must NOT drop any of the three same-timestamp primary lines.
        val candidate = PluginCandidateDocument(
            candidateKey = "same-ts",
            rawResult = null,
            originalDocument = doc
        )
        val outcome = PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = false,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned
        val rereadNoTr = LyricDocumentLoader.load(outcome.plan.content, testSource)!!.document
        assertEquals(4, rereadNoTr.lines.size)
        assertEquals(listOf("First", "Second", "Third", "Last"), rereadNoTr.lines.map { it.primary!!.fullText() })
    }

    @Test
    fun explicitCompanionTrackIsOmittedWhenToggledOffWithoutReportingFormatLoss() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "Hello", hasExplicitWords = false)
            ),
            translated = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "你好", hasExplicitWords = false)
            ),
            romanization = listOf(
                PluginLyricsLine(1_000L, 3_000L, lineText = "he lo", hasExplicitWords = false)
            )
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "comp",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )

        // With translation on, TTML includes bound translation
        val withTr = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = true,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned).plan
        val docWithTr = LyricDocumentLoader.load(withTr.content, testSource)!!.document
        assertEquals("你好", docWithTr.lines.single().primary!!.translations.single().fullText())
        assertTrue(docWithTr.lines.single().primary!!.transliterations.isEmpty())
        assertTrue("User-disabled romanization must not be reported as format loss", withTr.impactSummary.isEmpty())
        assertFalse(withTr.requiresConfirmation)

        // With translation off, TTML omits translation and reports zero format loss
        val withoutTr = (PluginLyricsWriteGuard.prepareWritePlan(
            sessionId = "s-1",
            songId = 1L,
            songPath = "/music/a.flac",
            target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.TTML, "a.ttml"),
            candidate = candidate,
            options = PluginLyricsRenderOptions(
                format = PluginLyricsRenderFormat.TTML,
                includeTranslation = false,
                includeRomanization = false
            ),
            targetSnapshot = WriteTargetSnapshot(
                target = WriteTargetIdentity.DirectFile("/music/a.ttml"),
                intent = WriteIntent.CREATE,
                inspection = TargetInspectionResult.NotFound
            )
        ) as PluginWritePrepareOutcome.Planned).plan
        val docWithoutTr = LyricDocumentLoader.load(withoutTr.content, testSource)!!.document
        assertTrue(docWithoutTr.lines.single().primary!!.translations.isEmpty())
        assertTrue("User-disabled companions must not trigger format loss", withoutTr.impactSummary.isEmpty())
        assertFalse(withoutTr.requiresConfirmation)
    }

    @Test
    fun structuredWordPluginWithPlainLrcSidecarWritesPlainLrcAndReportsWordTimingLoss() {
        val result = PluginLyricsResult(
            tags = emptyMap(),
            original = listOf(
                PluginLyricsLine(
                    start = 1_000L,
                    end = 2_500L,
                    words = listOf(
                        PluginLyricsWord(1_000L, 1_500L, "Hello "),
                        PluginLyricsWord(1_500L, 2_500L, "world")
                    )
                )
            ),
            translated = null,
            romanization = null
        )
        val candidate = PluginCandidateDocument(
            candidateKey = "word-plain",
            rawResult = result,
            originalDocument = result.toLyricDocument()!!
        )
        val options = PluginLyricsRenderOptions(format = PluginLyricsRenderFormat.PLAIN_LRC)

        for (inspection in listOf(
            TargetInspectionResult.NotFound,
            TargetInspectionResult.Occupied(PluginLyricsWriteGuard.digestOf("existing"))
        )) {
            val plan = (PluginLyricsWriteGuard.prepareWritePlan(
                sessionId = "s-1",
                songId = 1L,
                songPath = "/music/a.flac",
                target = PluginWriteTarget.Sidecar(LyricsSidecarFormat.LRC, "a.lrc"),
                candidate = candidate,
                options = options,
                targetSnapshot = WriteTargetSnapshot(
                    target = WriteTargetIdentity.DirectFile("/music/a.lrc"),
                    intent = if (inspection is TargetInspectionResult.NotFound) WriteIntent.CREATE else WriteIntent.OVERWRITE,
                    inspection = inspection
                )
            ) as PluginWritePrepareOutcome.Planned).plan

            assertEquals(ExportFormat.LRC, plan.actualFormat)
            assertFalse("Plain LRC must not emit inline word timestamps", plan.content.contains("<00:01."))
            assertTrue(plan.content.contains("[00:01.00]Hello world"))
            assertTrue(
                "Word timing loss must be reported",
                plan.impactSummary.items.any { it.detail == ExportLossDetail.WORD_TIMING }
            )
            assertTrue(plan.requiresConfirmation)
        }
    }
}
