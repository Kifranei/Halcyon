package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricMetadata
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.EditProblemReason
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.ReadablePosition
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.lyrics.ttml.TtmlWriter
import com.ella.music.data.metadata.TtmlContentValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

class Phase1ReviewRegressionTest {

    // P1 #2: Ruby-bearing TTML must pass ExportPlanner; dropped duplicate line or translation-only text must fail.
    @Test
    fun exportPlannerAcceptsRubyTtmlAndRejectsDroppedDuplicateOrTranslationOnlyPrimary() {
        val rubyTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word" xml:lang="ja">
              <body><div>
                <p begin="00:01.000" end="00:03.000" itunes:key="L1">
                  <span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span><span begin="00:02.000" end="00:03.000">なら</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(rubyTtml, LyricSource.ExternalFile("/music/a.ttml", "a.ttml"))!!
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected Ready for Ruby TTML, got $plan", plan is ExportPlan.Ready)

        // Anti-case 1: Two identical lines, buggy writer drops the second one -> GenerationFailed
        val dupDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Same line")))),
                DocumentLine("l2", startMs = 3000L, primary = Vocal("v2", startMs = 3000L, units = listOf(TextUnit("Same line"))))
            )
        )
        val droppedDupPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(dupDoc, LyricSource.ExternalFile("/music/dup.lrc", "dup.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) { _, fmt, _ ->
            FormatWriteResult(fmt, "[00:01.00]Same line", emptyList(), emittedLineCount = 1)
        }
        assertEquals(ExportPlan.GenerationFailed, droppedDupPlan)

        // Anti-case 2: Primary text appears only inside a translation -> GenerationFailed
        val trOnlyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(
                    LyricDocument(
                        sourceFormat = LyricFormat.LRC,
                        lines = listOf(
                            DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Original"))))
                        )
                    ),
                    LyricSource.ExternalFile("/music/tr.lrc", "tr.lrc")
                ),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) { _, fmt, _ ->
            FormatWriteResult(fmt, "[00:01.00]WrongPrimary\n[00:01.00]Original", emptyList(), emittedLineCount = 1)
        }
        assertEquals(ExportPlan.GenerationFailed, trOnlyPlan)
    }

    // P1 #3: Partially untimed document and plain-text fallback estimated timing must return NeedsEdit.
    @Test
    fun untimedLineAndEstimatedPlainTextFallbackRequireEditInsteadOfReady() {
        val partialDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("a")))),
                DocumentLine("l2", startMs = null, primary = Vocal("v2", startMs = null, units = listOf(TextUnit("b"))))
            )
        )
        val partialPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(partialDoc, LyricSource.ExternalFile("/music/p.lrc", "p.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(partialPlan is ExportPlan.NeedsEdit)
        val partialEdit = partialPlan as ExportPlan.NeedsEdit
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, partialEdit.problem.reason)
        assertEquals(ReadablePosition.LineNumber(2), partialEdit.problem.position)

        val plainFallback = LyricDocumentLoader.loadPlainTextFallback(
            rawContent = "Line one\nLine two",
            source = LyricSource.EmbeddedTag("/music/p.mp3", "USLT")
        )!!
        val fallbackPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = plainFallback,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue(fallbackPlan is ExportPlan.NeedsEdit)
        assertEquals(EditProblemReason.MISSING_REQUIRED_TIMING, (fallbackPlan as ExportPlan.NeedsEdit).problem.reason)
        assertEquals(ReadablePosition.LineNumber(1), fallbackPlan.problem.position)
    }

    // P1 #4: Note-only TTML candidate must fail validation so later valid candidates are not masked.
    @Test
    fun noteOnlyTtmlIsNotPlayableAndDoesNotMaskValidCandidate() {
        val noteOnly = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">♪</p></div></body></tt>"""
        val valid = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1s">Hello world</p></div></body></tt>"""

        assertFalse(TtmlContentValidator.isValidTtmlLyrics(noteOnly))
        assertFalse(TtmlReader.read(noteOnly)!!.document.isPlayable())
        assertTrue(TtmlContentValidator.isValidTtmlLyrics(valid))

        val selected = listOf(noteOnly, valid).firstOrNull(TtmlContentValidator::isValidTtmlLyrics)
        assertEquals(valid, selected)
    }

    // P1 #5: Outer timed span wrapping Ruby container preserves Ruby on first read; multi-ruby records diagnostic.
    @Test
    fun outerTimedSpanPreservesInnerRubyAndRecordsFindingForMultiRubyWrapper() {
        val singleRubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="00:01.000" end="00:03.000">
                  <span begin="00:01.000" end="00:02.000"><span tts:ruby="container"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(singleRubyXml)!!
        val unit = loaded.document.lines.single().primary!!.units.single()
        assertEquals("運命", unit.text)
        assertEquals(1000L, unit.startMs)
        assertEquals(2000L, unit.endMs)
        assertEquals(listOf("さだめ"), unit.rubies.map { it.text })

        val multiRubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="00:01.000" end="00:03.000">
                  <span begin="00:01.000" end="00:03.000"><span tts:ruby="container"><span tts:ruby="base">運</span><span tts:ruby="text">うん</span></span><span tts:ruby="container"><span tts:ruby="base">命</span><span tts:ruby="text">めい</span></span></span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val multiLoaded = TtmlReader.read(multiRubyXml)!!
        val units = multiLoaded.document.lines.single().primary!!.units
        assertEquals(2, units.size)
        assertEquals("うん", units[0].rubies.single().text)
        assertEquals("めい", units[1].rubies.single().text)
        assertTrue(multiLoaded.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite })
    }

    // P1 #6: Online lyrics loader preserves TTML dual-bg/Ruby/transliteration and rejects malformed XML.
    @Test
    fun onlineLyricsLoaderPreservesRichTtmlAndRejectsMalformedXml() {
        val richOnlineTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
                xmlns:tts="http://www.w3.org/ns/ttml#styling"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word" xml:lang="ja">
              <head><metadata>
                <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                  <transliterations><transliteration xml:lang="ja-Latn">
                    <text for="L1"><span begin="00:01.000" end="00:02.000">hanabi</span></text>
                  </transliteration></transliterations>
                </iTunesMetadata>
              </metadata></head>
              <body><div>
                <p begin="00:01.000" end="00:04.000" itunes:key="L1">
                  <span begin="00:01.000" end="00:02.000" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                  <span ttm:role="x-bg" xml:id="b1" begin="00:02.000" end="00:03.000">(bg1)</span>
                  <span ttm:role="x-bg" xml:id="b2" begin="00:03.000" end="00:04.000">(bg2)</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = richOnlineTtml,
            onlineTranslation = "[00:01.00]烟花",
            onlinePronunciation = null,
            source = LyricSource.Online("netease", "12345")
        )
        assertNotNull(loaded)
        val line = loaded!!.document.lines.single()
        assertEquals(2, line.backgrounds.size)
        assertEquals("はなび", line.primary!!.units.first().rubies.single().text)
        assertEquals("hanabi", line.primary!!.transliterations.single().fullText())
        assertEquals("烟花", line.primary!!.translations.single().fullText())

        assertNull(
            LyricDocumentLoader.loadOnlineWithCompanions(
                rawLyrics = "<tt><body><p begin=\"1s\">broken",
                onlineTranslation = null,
                onlinePronunciation = null,
                source = LyricSource.Online("netease", "12345")
            )
        )
    }

    // P1 #7: Timestamps must always use ASCII digits regardless of JVM default Locale.
    @Test
    fun writersEmitAsciiTimestampsUnderArabicLocale() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale("ar"))
            val doc = LyricDocument(
                sourceFormat = LyricFormat.TTML,
                lines = listOf(
                    DocumentLine(
                        id = "l1",
                        startMs = 1234L,
                        endMs = 3456L,
                        primary = Vocal(
                            id = "v1",
                            startMs = 1234L,
                            endMs = 3456L,
                            units = listOf(TextUnit("Hello", startMs = 1234L, endMs = 3456L, hasExplicitTiming = true))
                        )
                    )
                )
            )
            val ttml = TtmlWriter.write(doc)
            assertTrue(ttml.contains("""begin="00:01.234""""))
            assertTrue(TtmlContentValidator.isValidTtmlLyrics(ttml))

            val lrc = DocumentFormatWriters.write(doc, ExportFormat.LRC).text
            assertTrue(lrc.contains("[00:01.234]Hello"))

            val elrc = DocumentFormatWriters.write(doc, ExportFormat.ELRC).text
            assertTrue(elrc.contains("[00:01.234]<00:01.234>Hello<00:03.456>"))
        } finally {
            Locale.setDefault(prev)
        }
    }

    // P2 #8, #9, #10, #11, #12
    @Test
    fun fixesAllPhase1P2SemanticEdgeCases() {
        // P2 #8: Direct <p> and <div><p> inside <body> are both preserved in document order
        val mixedBodyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body>
                <p begin="00:01.000" end="00:02.000">Direct P</p>
                <div><p begin="00:02.000" end="00:03.000">Div P</p></div>
              </body>
            </tt>
        """.trimIndent()
        val mixedDoc = TtmlReader.read(mixedBodyXml)!!.document
        assertEquals(listOf("Direct P", "Div P"), mixedDoc.lines.map { it.primary!!.fullText() })

        // P2 #9: <span end="2s">A</span>B preserves end-only timing across round-trip
        val endOnlyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="00:01.000" end="00:03.000"><span end="00:02.000">A</span>B</p>
              </div></body>
            </tt>
        """.trimIndent()
        val endOnlyDoc = TtmlReader.read(endOnlyXml)!!.document
        assertEquals(2000L, endOnlyDoc.lines.single().primary!!.units.first().endMs)
        val rewrittenEndOnly = TtmlWriter.write(endOnlyDoc)
        assertTrue(rewrittenEndOnly.contains("""<span end="00:02.000">A</span>"""))

        // P2 #10: LRC standalone end-marker preserved; overlapping endMs reports TIMING_STRUCTURE_CHANGED
        val lrcWithEnd = "[00:01.00]Hello\n[00:04.00]\n[00:05.00]Next"
        val loadedLrc = LyricDocumentLoader.load(lrcWithEnd, LyricSource.InMemory)!!
        val writtenLrc = DocumentFormatWriters.write(loadedLrc.document, ExportFormat.LRC)
        assertTrue(writtenLrc.text.contains("[00:04.00]"))

        val overlappingDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, endMs = 5000L, primary = Vocal("v1", startMs = 1000L, endMs = 5000L, units = listOf(TextUnit("First")))),
                DocumentLine("l2", startMs = 3000L, endMs = 6000L, primary = Vocal("v2", startMs = 3000L, endMs = 6000L, units = listOf(TextUnit("Second"))))
            )
        )
        val overlapRes = DocumentFormatWriters.write(overlappingDoc, ExportFormat.LRC)
        assertTrue(overlapRes.losses.any { it.category == ExportLossCategory.TIMING_STRUCTURE_CHANGED })

        // P2 #11 (upgraded in Phase 3): Direct LrcDocumentReader preserves file timeline 100ms without clamping
        val clampedLrc = "[offset:200]\n[00:00.10]Hello"
        val loadedClamped = LyricDocumentLoader.load(clampedLrc, LyricSource.ExternalFile("/music/c.lrc", "c.lrc"))!!
        assertEquals(100L, loadedClamped.document.lines.single().startMs)
        assertEquals(200L, loadedClamped.document.fileOffsetMs)
        assertEquals(0L, LegacyLyricsProjection.toLegacyResult(loadedClamped.document)!!.lyrics.single().timeMs)
        assertTrue(loadedClamped.findings.none { it.blocksInPlaceOverwrite })
        val clampedPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedClamped,
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue(clampedPlan is ExportPlan.Ready)
        assertTrue((clampedPlan as ExportPlan.Ready).output.text.contains("[offset:200]"))
        assertTrue(clampedPlan.output.text.contains("[00:00.10]Hello"))

        // P2 #12: LRC artist/album metadata preserved when written to TTML
        val metaDoc = LyricDocument(
            sourceFormat = LyricFormat.LRC,
            metadata = LyricMetadata(title = "Song", artist = "Singer", album = "Album"),
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("Line"))))
            )
        )
        val metaTtml = TtmlWriter.write(metaDoc)
        val rereadMeta = TtmlReader.read(metaTtml)!!.document
        assertEquals("Song", rereadMeta.metadata.title)
        assertEquals("Singer", rereadMeta.metadata.artist)
        assertEquals("Album", rereadMeta.metadata.album)
    }

    // End-to-end: real temp file + STPP provenance -> loader -> ExportPlanner
    @Test
    fun endToEndTempFileAndStppProvenanceFlowThroughExportPlanner() {
        val tmpDir = File(System.getProperty("java.io.tmpdir"), "halcyon_e2e_${System.nanoTime()}").apply { mkdirs() }
        try {
            val ttmlContent = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:01.000" end="00:02.000">Hello</p></div></body></tt>"""
            val sidecar = File(tmpDir, "track.ttml").apply { writeText(ttmlContent) }

            val fileLoaded = LyricDocumentLoader.load(
                rawContent = sidecar.readText(),
                source = LyricSource.ExternalFile(
                    path = sidecar.absolutePath,
                    displayName = sidecar.name,
                    contentDigest = LyricDocumentLoader.sha256Hex(ttmlContent)
                )
            )!!
            val shifted = fileLoaded.document.copy(
                lines = fileLoaded.document.lines.map { it.copy(startMs = 1100L) }
            )
            val saveFilePlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = fileLoaded.copy(document = shifted),
                    revision = 1L,
                    original = fileLoaded.document,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalUnchanged
                )
            )
            assertTrue(saveFilePlan is ExportPlan.Ready)
            assertEquals(TargetScope.ORIGINAL_ONLY, (saveFilePlan as ExportPlan.Ready).output.targetScope)

            val stppLoaded = LyricDocumentLoader.load(
                rawContent = ttmlContent,
                source = LyricSource.EmbeddedStpp("/music/track.m4a", LyricDocumentLoader.sha256Hex(ttmlContent))
            )!!
            val saveStppPlan = ExportPlanner.planExport(
                ExportRequest(
                    lyrics = stppLoaded.copy(document = shifted),
                    revision = 1L,
                    original = stppLoaded.document,
                    intent = ExportIntent.SaveOriginal,
                    destination = TargetState.OriginalReadOnly
                )
            )
            assertTrue(saveStppPlan is ExportPlan.OfferCopy)
            val stppOffer = saveStppPlan as ExportPlan.OfferCopy
            assertEquals(CopyReason.SOURCE_READ_ONLY, stppOffer.reason)
            assertEquals(TargetScope.NEW_COPY_ONLY, stppOffer.output.targetScope)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    // Phase 2 P1 #1: Online translation and word-timed pronunciation survive projection to legacy player.
    @Test
    fun onlineCompanionsProjectIntoLegacyPlayerWithTimedPronunciationWords() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Line">
              <body><div>
                <p begin="00:01.000" end="00:03.000">花火</p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = ttml,
            onlineTranslation = "[00:01.00]烟花",
            onlinePronunciation = "[00:01.00]<00:01.00>ha<00:02.00>na<00:02.50>bi<00:03.00>",
            source = LyricSource.Online("netease", "999")
        )
        assertNotNull(loaded)
        val pronTrack = loaded!!.document.lines.single().primary!!.transliterations.single()
        assertTrue("Expected timed parts on ONLINE transliteration", pronTrack.parts.isNotEmpty())

        val projected = LegacyLyricsProjection.toLegacyResult(loaded.document)
        assertNotNull(projected)
        val line = projected!!.lyrics.single()
        assertEquals("烟花", line.translation)
        assertNotNull(line.pronunciation)
        assertTrue("Expected timed pronunciationWords in legacy projection", line.pronunciationWords.size >= 3)
        assertEquals(1000L, line.pronunciationWords[0].startMs)
        assertEquals(2000L, line.pronunciationWords[1].startMs)
        assertEquals(2500L, line.pronunciationWords[2].startMs)
    }

    // Phase 2 P1 #2: LRC with only [ar:] and [al:] exports namespace-valid TTML with xmlns:amll bound.
    @Test
    fun lrcWithOnlyArtistAndAlbumExportsNamespaceAwareValidTtml() {
        val lrc = "[ar:ABC]\n[al:DEF]\n[00:01.00]Hello"
        val loaded = LyricDocumentLoader.load(lrc, LyricSource.ExternalFile("/music/a.lrc", "a.lrc"))!!
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue(plan is ExportPlan.Ready)
        val xml = (plan as ExportPlan.Ready).output.text
        assertTrue(xml.contains("xmlns:amll="))

        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val dom = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        assertEquals("tt", dom.documentElement.localName)
    }

    // Phase 2 P1 #3: Single unit independently inherits missing begin/end; multi-unit outer timing records finding.
    @Test
    fun outerBeginAndInnerEndMergeOnSingleUnitAndFlagMultiUnitConstraint() {
        val plainXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s" end="3s"><span end="2.5s">One</span></span>Two</p>
              </div></body>
            </tt>
        """.trimIndent()
        val plainLoaded = TtmlReader.read(plainXml)!!
        val firstUnit = plainLoaded.document.lines.single().primary!!.units.first()
        assertEquals("One", firstUnit.text)
        assertEquals(2000L, firstUnit.startMs)
        assertEquals(2500L, firstUnit.endMs)
        assertTrue(TtmlWriter.write(plainLoaded.document).contains("<span begin=\"00:02.000\" end=\"00:02.500\">One</span>Two"))

        val rubyXml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:tts="http://www.w3.org/ns/ttml#styling">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s"><span tts:ruby="container" end="2.5s"><span tts:ruby="base">運命</span><span tts:ruby="text">さだめ</span></span></span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val rubyLoaded = TtmlReader.read(rubyXml)!!
        val rubyUnit = rubyLoaded.document.lines.single().primary!!.units.single()
        assertEquals(2000L, rubyUnit.startMs)
        assertEquals(2500L, rubyUnit.endMs)
        assertEquals(listOf("さだめ"), rubyUnit.rubies.map { it.text })

        val multiMixedXml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1s" end="5s"><span begin="2s" end="4s"><span end="2.5s">One</span>Two</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val multiLoaded = TtmlReader.read(multiMixedXml)!!
        assertTrue(multiLoaded.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite })
    }

    // Phase 2 P2 #4: Placeholder ♪ and same-timestamp chorus do not falsely trigger GenerationFailed.
    @Test
    fun lrcAndElrcExportHandleNotePlaceholderAndSimultaneousPrimaryLines() {
        val placeholderDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("♪")))),
                DocumentLine("l2", startMs = 2000L, primary = Vocal("v2", startMs = 2000L, units = listOf(TextUnit("Hello"))))
            )
        )
        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(placeholderDoc, LyricSource.ExternalFile("/music/n.ttml", "n.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertFalse("LRC with ♪ placeholder should not fail", lrcPlan is ExportPlan.GenerationFailed)

        val elrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(placeholderDoc, LyricSource.ExternalFile("/music/n.ttml", "n.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertFalse("ELRC with ♪ placeholder should not fail", elrcPlan is ExportPlan.GenerationFailed)

        val simultaneousDoc = LyricDocument(
            sourceFormat = LyricFormat.TTML,
            lines = listOf(
                DocumentLine("l1", startMs = 1000L, primary = Vocal("v1", startMs = 1000L, units = listOf(TextUnit("One")))),
                DocumentLine("l2", startMs = 1000L, primary = Vocal("v2", startMs = 1000L, units = listOf(TextUnit("Two"))))
            )
        )
        val simPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(simultaneousDoc, LyricSource.ExternalFile("/music/s.ttml", "s.ttml")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Simultaneous 1s lines without role loss should not fabricate rounding collision, got $simPlan", simPlan is ExportPlan.Ready)
    }

    // Phase 2 P2 #5: Unplayable note-only online TTML returns null so fallback online source is consulted.
    @Test
    fun unplayableOnlineTtmlReturnsNullSoFallbackSourceCanBeTried() {
        val noteOnly = "<tt xmlns=\"http://www.w3.org/ns/ttml\"><body><div><p begin=\"1s\">♪</p></div></body></tt>"
        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = noteOnly,
            onlineTranslation = null,
            onlinePronunciation = null,
            source = LyricSource.Online("netease", "1")
        )
        assertNull(loaded)
    }
}
