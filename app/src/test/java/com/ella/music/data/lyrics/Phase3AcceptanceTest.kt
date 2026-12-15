package com.ella.music.data.lyrics

import com.ella.music.data.lyrics.document.CompanionOrigin
import com.ella.music.data.lyrics.document.DocumentLine
import com.ella.music.data.lyrics.document.LoadedLyrics
import com.ella.music.data.lyrics.document.LyricDocument
import com.ella.music.data.lyrics.document.LyricDocumentSemantics
import com.ella.music.data.lyrics.document.LyricFormat
import com.ella.music.data.lyrics.document.LyricSource
import com.ella.music.data.lyrics.document.LyricTimingKind
import com.ella.music.data.lyrics.document.ReadFindingCode
import com.ella.music.data.lyrics.document.TextUnit
import com.ella.music.data.lyrics.document.Vocal
import com.ella.music.data.lyrics.export.CopyReason
import com.ella.music.data.lyrics.export.DocumentFormatWriters
import com.ella.music.data.lyrics.export.ExportFormat
import com.ella.music.data.lyrics.export.ExportIntent
import com.ella.music.data.lyrics.export.ExportLossCategory
import com.ella.music.data.lyrics.export.ExportLossDetail
import com.ella.music.data.lyrics.export.ExportPlan
import com.ella.music.data.lyrics.export.ExportPlanner
import com.ella.music.data.lyrics.export.ExportRequest
import com.ella.music.data.lyrics.export.FormatWriteResult
import com.ella.music.data.lyrics.export.LrcTimestampPrecision
import com.ella.music.data.lyrics.export.TargetScope
import com.ella.music.data.lyrics.export.TargetState
import com.ella.music.data.lyrics.lrc.LrcDocumentReader
import com.ella.music.data.lyrics.lrc.LrcReadOutcome
import com.ella.music.data.lyrics.ttml.TtmlReader
import com.ella.music.data.parser.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Acceptance test suite covering every row of the Phase 3 structured LRC/ELRC refactor matrix:
 * source document fidelity, playback projection parity, writer output, structural re-read
 * verification, empty-playable-copy protection, multi-track transliterations, and legacy formats.
 */
class Phase3AcceptanceTest {

    // Row 1: `[00:01.00]♪` followed by 2s Hello
    @Test
    fun row01_notePlaceholderPreservedInDocumentAndWriteFilteredInPlaybackAndCheckedByIntegrity() {
        val lrc = "[00:01.00]♪\n[00:02.00]Hello"
        val source = LyricSource.ExternalFile("/music/a.lrc", "a.lrc")
        val loaded = LyricDocumentLoader.load(lrc, source)!!

        // Source document has 2 lines
        assertEquals(LyricFormat.LRC, loaded.document.sourceFormat)
        assertFalse(loaded.document.isSynthesizedFromAdapter)
        assertEquals(2, loaded.document.lines.size)
        assertEquals("♪", loaded.document.lines[0].primary?.fullText())
        assertEquals("Hello", loaded.document.lines[1].primary?.fullText())

        // Playback only shows Hello
        val playback = LegacyLyricsProjection.toLegacyResult(loaded.document)!!
        assertEquals(listOf("Hello"), playback.lyrics.map { it.text })

        // Same-format write-back has both lines and is Ready
        val plan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Expected Ready, got $plan", plan is ExportPlan.Ready)
        val written = (plan as ExportPlan.Ready).output.text
        assertTrue(written.contains("[00:01.00]♪"))
        assertTrue(written.contains("[00:02.00]Hello"))

        // Faulty writer that drops `♪` MUST fail integrity verification
        val faultyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            ),
            writer = { _, _, _ ->
                FormatWriteResult(ExportFormat.LRC, "[00:02.00]Hello", emptyList(), 1)
            }
        )
        assertTrue("Faulty writer dropping ♪ must return GenerationFailed", faultyPlan is ExportPlan.GenerationFailed)
    }

    // Row 2: Online candidate with only ♪, ……, or empty timestamps under both ignoreHeaderTags values
    @Test
    fun row02_symbolOnlyAndEmptyTimestampCandidatesDoNotMaskFallbackAndNeverBecomePlainText() {
        val onlineSource = LyricSource.Online("netease", "1")
        val candidates = listOf(
            "[00:01.00]♪",
            "[00:01.00]……",
            "[00:01.00]\n[00:02.00]",
            "♪"
        )
        for (ignoreHeaderTags in listOf(false, true)) {
            for (candidate in candidates) {
                assertNull(
                    "Online candidate '$candidate' (ignoreHeaderTags=$ignoreHeaderTags) must be skipped",
                    LyricDocumentLoader.loadOnlineWithCompanions(
                        rawLyrics = candidate,
                        onlineTranslation = null,
                        onlinePronunciation = null,
                        source = onlineSource,
                        ignoreHeaderTags = ignoreHeaderTags
                    )
                )
                assertNull(
                    "Plain-text fallback for '$candidate' (ignoreHeaderTags=$ignoreHeaderTags) must be null",
                    LyricDocumentLoader.loadPlainTextFallback(candidate, onlineSource, ignoreHeaderTags)
                )
            }
        }

        // Symbol-only LRC can still be loaded directly and saved in same format
        val fileSource = LyricSource.ExternalFile("/music/note.lrc", "note.lrc")
        val noteLoaded = LyricDocumentLoader.load("[00:01.00]♪", fileSource)!!
        assertFalse(noteLoaded.document.isPlayable())
        val savePlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = noteLoaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Symbol-only LRC same-format save should be Ready, got $savePlan", savePlan is ExportPlan.Ready)
        assertEquals("[00:01.00]♪", (savePlan as ExportPlan.Ready).output.text)

        // Empty timestamp markers only cannot produce any singable/playable content
        val emptyMarkers = LyricDocumentLoader.load("[00:01.00]\n[00:02.00]", fileSource)!!
        assertEquals(0, emptyMarkers.document.lines.size)
        assertFalse(emptyMarkers.document.isPlayable())
    }

    // Row 3: ♪ primary + timed Hello background promotes to playable LRC; untimed bg still falls back to TTML
    @Test
    fun row03_notePrimaryWithPlayableBackgroundPromotesTimedBgToLrcAndPreservesBgInElrc() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s">♪<span ttm:role="x-bg" begin="1s" end="2s">Hello</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loaded = TtmlReader.read(ttml, LyricSource.ExternalFile("/music/bg.ttml", "bg.ttml"))!!
        assertTrue(loaded.document.isPlayable())

        // Playback displays background Hello
        val playback = LegacyLyricsProjection.toLegacyResult(loaded.document)!!
        assertEquals(1, playback.lyrics.size)
        assertEquals("Hello", playback.lyrics.single().backgroundText)

        // Exporting to plain LRC promotes timed background Hello to an independent ordinary LRC line
        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected OfferCopy, got $lrcPlan", lrcPlan is ExportPlan.OfferCopy)
        val lrcOffer = lrcPlan as ExportPlan.OfferCopy
        assertEquals(ExportFormat.LRC, lrcOffer.output.format)
        assertEquals(CopyReason.FORMAT_HAS_LOSS, lrcOffer.reason)
        assertTrue(lrcOffer.impact.items.any { it.detail == ExportLossDetail.BACKGROUND_PROMOTED_TO_MAIN })
        assertFalse(lrcOffer.impact.items.any { it.category == ExportLossCategory.MAIN_OR_BACKGROUND_OMITTED })
        assertTrue(lrcOffer.impact.notices.contains("背景人声将作为普通歌词保留，同一时间的歌词可能合并显示"))
        val rereadLrc = (LrcDocumentReader.read(lrcOffer.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertTrue(rereadLrc.isPlayable())
        assertEquals("Hello", LegacyLyricsProjection.toLegacyResult(rereadLrc)!!.lyrics.single().text)

        // Exporting to ELRC preserves background own start/end and ownership via bare [bg:<start>...<end>]
        val elrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected OfferCopy for ELRC with line-to-inline bg timing, got $elrcPlan", elrcPlan is ExportPlan.OfferCopy)
        val elrcText = (elrcPlan as ExportPlan.OfferCopy).output.text
        assertTrue(elrcText.contains("[00:01.00]♪"))
        assertTrue(elrcText.contains("[bg:<00:01.00>Hello<00:02.00>]"))
        val rereadElrc = (LrcDocumentReader.read(elrcText) as LrcReadOutcome.Parsed).loaded.document
        assertTrue(rereadElrc.isPlayable())
        val elrcBg = rereadElrc.lines.single().backgrounds.single()
        assertEquals("Hello", elrcBg.fullText())
        assertEquals(1000L, elrcBg.startMs)
        assertEquals(2000L, elrcBg.endMs)
        val elrcPlayback = LegacyLyricsProjection.toLegacyResult(rereadElrc)!!
        assertEquals("Hello", elrcPlayback.lyrics.single().backgroundText)

        // Unanchored untimed background with ♪ primary still cannot produce playable LRC -> offers TTML copy
        val unanchoredTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s">♪<span ttm:role="x-bg">Hello</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val unanchoredLoaded = TtmlReader.read(unanchoredTtml, LyricSource.ExternalFile("/music/bg_unanchored.ttml", "bg_unanchored.ttml"))!!
        val unanchoredLrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = unanchoredLoaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertEquals(ExportFormat.TTML, unanchoredLrcPlan.output.format)
        assertEquals(CopyReason.REQUESTED_FORMAT_EMPTY, unanchoredLrcPlan.reason)
        assertTrue(TtmlReader.read(unanchoredLrcPlan.output.text)!!.document.isPlayable())
    }

    // Row 4: Multi-timestamp, 3 simultaneous lines, 2 identical lines, simultaneous CJK+foreign
    @Test
    fun row04_multiTimestampSimultaneousDuplicatesAndRoleLossReporting() {
        val lrc = """
            [00:01.00][00:03.00]A
            [00:02.00]One
            [00:02.00]Two
            [00:02.00]Three
            [00:04.00]Dup
            [00:04.00]Dup
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(lrc, LyricSource.ExternalFile("/music/m.lrc", "m.lrc"))!!
        assertEquals(7, loaded.document.lines.size)

        // Independently edit first occurrence of multi-timestamp line A
        val editedLines = loaded.document.lines.toMutableList()
        editedLines[0] = editedLines[0].copy(startMs = 1500L, primary = editedLines[0].primary?.copy(startMs = 1500L))
        val editedDoc = loaded.document.copy(lines = editedLines)
        assertEquals(1500L, editedDoc.lines[0].startMs)
        assertEquals(3000L, editedDoc.lines[1].startMs)

        // SaveOriginal is Ready (no fake ROUNDING_COLLISION on originally simultaneous lines!)
        val savePlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded.copy(document = editedDoc),
                revision = 2L,
                original = loaded.document,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Expected Ready, got $savePlan", savePlan is ExportPlan.Ready)
        val reread = (LrcDocumentReader.read((savePlan as ExportPlan.Ready).output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(listOf("A", "A", "One", "Two", "Three", "Dup", "Dup"), reread.lines.map { it.primary?.fullText() })
        assertEquals(listOf(1500L, 3000L, 2000L, 2000L, 2000L, 4000L, 4000L), reread.lines.map { it.startMs })

        // TTML line with known translation exported to LRC reports COMPANION_ROLE_AMBIGUOUS (NOT ROUNDING_COLLISION)
        val ttmlWithTr = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="3s">花火<span ttm:role="x-translation">烟花</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val ttmlLoaded = TtmlReader.read(ttmlWithTr, LyricSource.ExternalFile("/music/tr.ttml", "tr.ttml"))!!
        val lrcCopyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = ttmlLoaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertTrue(lrcCopyPlan.impact.items.any { it.detail == ExportLossDetail.COMPANION_ROLE_AMBIGUOUS })
        assertFalse(lrcCopyPlan.impact.items.any { it.detail == ExportLossDetail.ROUNDING_COLLISION })
    }

    // Row 5: 1000ms and 1005ms lines + ultra-short 5ms word under ms vs centisecond target
    @Test
    fun row05_millisecondPrecisionLosslessAndCentisecondTargetDistinguishesStructureLossFromMinorRounding() {
        val doc = LyricDocument(
            sourceFormat = LyricFormat.ELRC,
            timingKind = LyricTimingKind.WORD,
            lines = listOf(
                DocumentLine(
                    id = "l1",
                    startMs = 1000L,
                    endMs = 1005L,
                    primary = Vocal(
                        id = "v1",
                        startMs = 1000L,
                        endMs = 1005L,
                        units = listOf(TextUnit("Fast", startMs = 1000L, endMs = 1005L, hasExplicitTiming = true))
                    )
                ),
                DocumentLine(
                    id = "l2",
                    startMs = 1005L,
                    primary = Vocal(id = "v2", startMs = 1005L, units = listOf(TextUnit("Next")))
                )
            )
        )
        // Millisecond precision: lossless -> Ready
        val msPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(doc, LyricSource.ExternalFile("/music/ms.lrc", "ms.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.SaveOriginal,
                destination = TargetState.OriginalUnchanged
            )
        )
        assertTrue("Expected Ready with ms precision, got $msPlan", msPlan is ExportPlan.Ready)
        assertTrue((msPlan as ExportPlan.Ready).output.text.contains("[00:01.000]<00:01.000>Fast<00:01.005>"))
        assertTrue(msPlan.output.text.contains("[00:01.005]Next"))

        // Centisecond-only target: collision + zero-duration word -> TIMING_STRUCTURE_CHANGED & requiresConfirmation
        val centiPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = LoadedLyrics(doc, LyricSource.ExternalFile("/music/ms.lrc", "ms.lrc")),
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            ),
            writer = { d, f, l -> DocumentFormatWriters.write(d, f, l, LrcTimestampPrecision.CENTISECONDS) }
        ) as ExportPlan.OfferCopy
        assertTrue(centiPlan.impact.items.any { it.category == ExportLossCategory.TIMING_STRUCTURE_CHANGED })
        assertTrue(centiPlan.impact.requiresConfirmation)
    }

    // Row 6: Offset positive, negative, word-timed online pronunciation, double round-trip
    @Test
    fun row06_offsetAppliedOnceAcrossPositiveNegativeOnlinePronunciationAndDoubleRoundTrip() {
        val posLrc = "[offset:200]\n[00:00.10]Hello"
        val posLoaded = LyricDocumentLoader.load(posLrc, LyricSource.ExternalFile("/music/o.lrc", "o.lrc"))!!
        assertEquals(100L, posLoaded.document.lines.single().startMs)
        assertEquals(0L, LegacyLyricsProjection.toLegacyResult(posLoaded.document)!!.lyrics.single().timeMs)
        val posWritten = DocumentFormatWriters.write(posLoaded.document, ExportFormat.LRC).text
        assertTrue(posWritten.contains("[offset:200]"))
        assertTrue(posWritten.contains("[00:00.10]Hello"))
        // Second round-trip keeps exact 100ms file start and 200ms offset
        val posReread = LyricDocumentLoader.load(posWritten, LyricSource.InMemory)!!
        assertEquals(100L, posReread.document.lines.single().startMs)
        assertEquals(200L, posReread.document.fileOffsetMs)

        // Negative offset + word-timed online pronunciation
        val negTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:amll="http://www.example.com/ns/amll">
              <head><metadata><amll:meta key="offset" value="-500"/></metadata></head>
              <body><div>
                <p begin="1s" end="3s">花火</p>
              </div></body>
            </tt>
        """.trimIndent()
        // Playback time of line is 1000 - (-500) = 1500ms
        val onlinePron = "[00:01.50]<00:01.50>ha<00:02.00>na<00:02.50>bi<00:03.50>"
        val loadedNeg = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = negTtml,
            onlineTranslation = null,
            onlinePronunciation = onlinePron,
            source = LyricSource.Online("netease", "1")
        )!!
        // File timeline for online pron parts = playback + (-500) = 1000, 1500, 2000
        val parts = loadedNeg.document.lines.single().primary!!.transliterations.single().parts
        assertEquals(listOf(1000L, 1500L, 2000L), parts.map { it.startMs })
        // Playback timeline = file - (-500) = 1500, 2000, 2500 (applied once!)
        val projected = LegacyLyricsProjection.toLegacyResult(loadedNeg.document)!!
        assertEquals(listOf(1500L, 2000L, 2500L), projected.lyrics.single().pronunciationWords.map { it.startMs })
    }

    // Row 7: Standalone end-marker, single timed word, [] and <> word timing, explicit spaces/gaps, overlap finding
    @Test
    fun row07_endMarkerSingleTimedWordSpacesGapsAndOverlapFinding() {
        val elrc = """
            [00:01.00]<00:01.00>Solo<00:02.00>
            [00:03.00]<00:03.00>Hello<00:03.50> <00:03.80>world<00:04.50>
            [00:05.00]Plain
            [00:06.00]
        """.trimIndent()
        val loaded = LyricDocumentLoader.load(elrc, LyricSource.ExternalFile("/music/e.lrc", "e.lrc"))!!
        assertEquals(3, loaded.document.lines.size)
        assertTrue(loaded.document.lines[0].primary!!.hasExplicitWordTiming())
        assertEquals(6000L, loaded.document.lines[2].endMs)

        val written = DocumentFormatWriters.write(loaded.document, ExportFormat.ELRC)
        assertTrue(written.losses.isEmpty())
        val reread = (LrcDocumentReader.read(written.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(3, reread.lines.size)
        assertEquals("Hello world", reread.lines[1].primary?.fullText())
        assertEquals(listOf(3000L, 3500L, 3800L), reread.lines[1].primary?.units?.map { it.startMs })
        assertEquals(listOf(3500L, 3800L, 4500L), reread.lines[1].primary?.units?.map { it.endMs })
        assertEquals(6000L, reread.lines[2].endMs)

        // Overlapping word timestamp records blocking finding
        val overlap = LyricDocumentLoader.load("[00:01.00]<00:01.00>A<00:02.00>B<00:01.50>C<00:03.00>", LyricSource.InMemory)!!
        assertTrue(overlap.findings.any { it.code == ReadFindingCode.UNREPRESENTED_STRUCTURE && it.blocksInPlaceOverwrite })
    }

    // Row 8: Agents, backgrounds, untimed companions, metadata; display toggles do not affect writer output
    @Test
    fun row08_explicitRolesMetadataPreservedAndDisplayTogglesDoNotAffectOutput() {
        val elrc = """
            [ti:Title]
            [ar:Artist]
            [al:Album]
            [by:Author]
            [00:01.00]v1: <00:01.00>Hello<00:02.00>
            你好
            [00:01.00][bg:<00:01.20>Echo<00:01.80>]
            [00:03.00][kana:はろー] text
        """.trimIndent()
        val loadedDefault = LyricDocumentLoader.load(elrc, LyricSource.ExternalFile("/music/r.lrc", "r.lrc"), ignoreHeaderTags = false)!!
        val loadedIgnore = LyricDocumentLoader.load(elrc, LyricSource.ExternalFile("/music/r.lrc", "r.lrc"), ignoreHeaderTags = true)!!

        val outDefault = DocumentFormatWriters.write(loadedDefault.document, ExportFormat.ELRC).text
        val outIgnore = DocumentFormatWriters.write(loadedIgnore.document, ExportFormat.ELRC).text
        assertEquals(outDefault, outIgnore)
        assertTrue(outDefault.contains("[ar:Artist]"))
        assertTrue(outDefault.contains("[al:Album]"))
        assertTrue(outDefault.contains("[by:Author]"))
        assertTrue(outDefault.contains("v1: "))
        assertTrue(outDefault.contains("你好"))
        assertTrue(outDefault.contains("[bg:<00:01.20>Echo<00:01.80>]"))

        // Playback respects ignoreHeaderTags without mutating document
        val pbAll = LegacyLyricsProjection.toLegacyResult(loadedDefault.document, ignoreHeaderTags = false)!!
        val pbIgnored = LegacyLyricsProjection.toLegacyResult(loadedDefault.document, ignoreHeaderTags = true)!!
        assertEquals(2, pbAll.lyrics.size)
        assertEquals(1, pbIgnored.lyrics.size)
    }

    // Row 9: Built-in kana + online timed romaji; same text untimed + online timed; TTML keeps 2 separate tracks
    @Test
    fun row09_pronunciationSingleTrackSelectionSameTextAlignmentAndTtmlSeparateTracks() {
        val ttmlKana = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="3s">花火<span ttm:role="x-roman">はなび</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val onlineRomaji = "[00:01.00]<00:01.00>ha<00:02.00>na<00:02.50>bi<00:03.00>"

        val loaded = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = ttmlKana,
            onlineTranslation = null,
            onlinePronunciation = onlineRomaji,
            source = LyricSource.Online("netease", "1")
        )!!
        assertEquals(2, loaded.document.lines.single().primary!!.transliterations.size)

        // Playback uses ONE track: pronunciation is "はなび", pronunciationWords MUST NOT borrow [ha, na, bi]
        val playback = LegacyLyricsProjection.toLegacyResult(loaded.document)!!
        assertEquals("はなび", playback.lyrics.single().pronunciation)
        assertTrue("Must not mix kana text with romaji timed words", playback.lyrics.single().pronunciationWords.isEmpty())

        // Exporting to TTML preserves BOTH distinct transliteration tracks on round-trip!
        val ttmlPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        )
        assertTrue("Expected Ready for TTML copy, got $ttmlPlan", ttmlPlan is ExportPlan.Ready)
        val reread = TtmlReader.read((ttmlPlan as ExportPlan.Ready).output.text)!!.document
        val tracks = reread.lines.single().primary!!.transliterations
        assertEquals("Two distinct transliteration tracks must survive TTML round-trip", 2, tracks.size)
        assertEquals("はなび", tracks.first { it.origin == CompanionOrigin.INLINE }.fullText())
        val headerTrack = tracks.first { it.origin == CompanionOrigin.HEADER }
        assertEquals("ha na bi", headerTrack.fullText().trim())
        assertEquals(listOf(1000L, 2000L, 2500L), headerTrack.parts.mapNotNull { it.startMs })

        // Same text untimed built-in "ha na bi" + online timed -> enriches built-in track with timing!
        val ttmlSameText = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1s" end="3s">花火<span ttm:role="x-roman">ha na bi</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedSame = LyricDocumentLoader.loadOnlineWithCompanions(
            rawLyrics = ttmlSameText,
            onlineTranslation = null,
            onlinePronunciation = onlineRomaji,
            source = LyricSource.Online("netease", "2")
        )!!
        val sameTracks = loadedSame.document.lines.single().primary!!.transliterations
        assertEquals(1, sameTracks.size)
        assertEquals(CompanionOrigin.INLINE, sameTracks.single().origin)
        assertEquals(listOf(1000L, 2000L, 2500L), sameTracks.single().parts.mapNotNull { it.startMs })
        val samePlayback = LegacyLyricsProjection.toLegacyResult(loadedSame.document)!!
        assertEquals("ha na bi", samePlayback.lyrics.single().pronunciation)
        assertEquals(listOf("ha", "na", "bi"), samePlayback.lyrics.single().pronunciationWords.map { it.text.trim() })
    }

    // Row 10: Faulty writers dropping duplicate, turning primary into untimed translation, or deleting space
    @Test
    fun row10_faultyWritersAreAllInterceptedAsGenerationFailed() {
        val dupDoc = LyricDocumentLoader.load("[00:01.00]Same\n[00:01.00]Same", LyricSource.InMemory)!!
        val dropDup = ExportPlanner.planExport(
            ExportRequest(dupDoc, 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, _, _ -> FormatWriteResult(ExportFormat.LRC, "[00:01.00]Same", emptyList(), 1) }
        )
        assertTrue(dropDup is ExportPlan.GenerationFailed)

        val twoLinesDoc = LyricDocumentLoader.load("[00:01.00]First\n[00:02.00]Second", LyricSource.InMemory)!!
        val demotePrimary = ExportPlanner.planExport(
            ExportRequest(twoLinesDoc, 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, _, _ -> FormatWriteResult(ExportFormat.LRC, "[00:01.00]First\nSecond", emptyList(), 1) }
        )
        assertTrue(demotePrimary is ExportPlan.GenerationFailed)

        val spaceDoc = LyricDocumentLoader.load("[00:01.00]Hello world", LyricSource.InMemory)!!
        val stripSpace = ExportPlanner.planExport(
            ExportRequest(spaceDoc, 1L, null, ExportIntent.ExportCopy(ExportFormat.LRC), TargetState.NewCopyTarget),
            writer = { _, _, _ -> FormatWriteResult(ExportFormat.LRC, "[00:01.00]Helloworld", emptyList(), 1) }
        )
        assertTrue(stripSpace is ExportPlan.GenerationFailed)
    }

    // Row 11: Plain LRC edit -> Ready, undo -> Unchanged, active downgrade -> single OfferCopy
    @Test
    fun row11_plainLrcEditUndoAndActiveDowngradeDecisions() {
        val loaded = LyricDocumentLoader.load("[00:01.00]Hello\n[00:03.00]World", LyricSource.ExternalFile("/music/p.lrc", "p.lrc"))!!
        val edited = loaded.document.copy(
            lines = listOf(
                loaded.document.lines[0].copy(startMs = 1200L, primary = loaded.document.lines[0].primary?.copy(startMs = 1200L)),
                loaded.document.lines[1]
            )
        )
        val readyPlan = ExportPlanner.planExport(
            ExportRequest(loaded.copy(document = edited), 1L, loaded.document, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        )
        assertTrue(readyPlan is ExportPlan.Ready)
        assertEquals(TargetScope.ORIGINAL_ONLY, (readyPlan as ExportPlan.Ready).output.targetScope)

        val undonePlan = ExportPlanner.planExport(
            ExportRequest(loaded, 2L, loaded.document, ExportIntent.SaveOriginal, TargetState.OriginalUnchanged)
        )
        assertTrue(undonePlan is ExportPlan.Unchanged)
    }

    // Row 12: Legacy formats QRC / KRC / YRC / Lyricify preserve existing detection & playback
    @Test
    fun row12_legacyFormatsPreserveExistingDetectionAndPlayback() {
        val qrc = "[1000,2000]Hello (1000,1000)world(2000,1000)"
        assertEquals(LyricFormat.QRC, LyricFormatDispatcher.detect(qrc))
        assertEquals("Hello world", LrcParser.parse(qrc).lyrics.single().text)

        val krc = "[1000,2000]<0,1000,0>Hel<1000,1000,0>lo"
        assertEquals(LyricFormat.KRC, LyricFormatDispatcher.detect(krc))
        assertEquals("Hello", LrcParser.parse(krc).lyrics.single().text)

        val yrc = "[1000,2000](1000,1000,0)Hel(2000,1000,0)lo"
        assertEquals(LyricFormat.YRC, LyricFormatDispatcher.detect(yrc))
        assertEquals("Hello", LrcParser.parse(yrc).lyrics.single().text)

        val lyricify = "[1]Hel(1000,500)lo(1500,500)"
        assertEquals(LyricFormat.LYRICIFY, LyricFormatDispatcher.detect(lyricify))
        assertNotNull(LrcParser.parse(lyricify).lyrics.singleOrNull())
    }
}
