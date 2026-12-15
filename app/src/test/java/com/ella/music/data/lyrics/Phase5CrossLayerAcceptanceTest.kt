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

class Phase5CrossLayerAcceptanceTest {

    private val minimalRichTtml = """
        <tt xmlns="http://www.w3.org/ns/ttml"
            xmlns:ttm="http://www.w3.org/ns/ttml#metadata"
            xmlns:tts="http://www.w3.org/ns/ttml#styling"
            xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
            xmlns:amll="http://www.example.com/ns/amll"
            itunes:timing="Word" xml:lang="ja">
          <head>
            <metadata>
              <ttm:agent type="person" xml:id="v1"/>
              <amll:meta key="offset" value="200"/>
              <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                <translations>
                  <translation type="subtitle" xml:lang="zh-Hans">
                    <text for="L1">在夏日夜空绽放的花火</text>
                    <text for="L1"><span ttm:role="x-bg" for="bg-1">（第一和声译文）</span></text>
                    <text for="L1"><span ttm:role="x-bg" for="bg-2">（第二和声译文）</span></text>
                  </translation>
                </translations>
                <transliterations>
                  <transliteration xml:lang="ja-Latn">
                    <text for="L1">
                      <span begin="00:01.000" end="00:01.400">natsu</span>
                      <span begin="00:01.400" end="00:01.800">no</span>
                      <span begin="00:01.800" end="00:02.200">yozora</span>
                      <span begin="00:02.200" end="00:02.600">ni</span>
                      <span begin="00:02.600" end="00:03.200">hanabi</span>
                    </text>
                  </transliteration>
                </transliterations>
              </iTunesMetadata>
            </metadata>
          </head>
          <body>
            <div>
              <p begin="00:01.000" end="00:04.500" ttm:agent="v1" itunes:key="L1">
                <span begin="00:01.000" end="00:01.400" tts:ruby="container"><span tts:ruby="base">夏</span><span tts:ruby="text">なつ</span></span><span begin="00:01.400" end="00:01.800">の</span><span begin="00:01.800" end="00:02.200" tts:ruby="container"><span tts:ruby="base">夜空</span><span tts:ruby="text">よぞら</span></span><span begin="00:02.200" end="00:02.600">に</span><span begin="00:02.600" end="00:03.200" tts:ruby="container"><span tts:ruby="base">花火</span><span tts:ruby="text">はなび</span></span>
                <span ttm:role="x-bg" xml:id="bg-1" begin="00:03.300" end="00:03.800"><span begin="00:03.300" end="00:03.800">(la la)</span></span>
                <span ttm:role="x-bg" xml:id="bg-2" begin="00:03.900" end="00:04.400"><span begin="00:03.900" end="00:04.400">(ah ah)</span></span>
              </p>
            </div>
          </body>
        </tt>
    """.trimIndent()

    @Test
    fun externalDedicatedStandardAndRealMp4StppYieldIdenticalSemanticsAndDistinctSources() {
        val ttmlFile = File.createTempFile("phase5-cross", ".ttml")
        val m4aFile = File.createTempFile("phase5-cross", ".m4a")
        try {
            ttmlFile.writeText(minimalRichTtml, StandardCharsets.UTF_8)
            m4aFile.writeBytes(buildMinimalMp4WithStpp(minimalRichTtml.toByteArray(StandardCharsets.UTF_8)))

            // 1. External TTML file
            val externalContent = ttmlFile.readText(StandardCharsets.UTF_8)
            val externalLoaded = LyricDocumentLoader.load(
                externalContent,
                LyricSource.ExternalFile(
                    path = ttmlFile.absolutePath,
                    displayName = ttmlFile.name,
                    contentDigest = LyricDocumentLoader.sha256Hex(externalContent)
                )
            )!!

            // 2. Dedicated embedded tag (TTMLLYRICS)
            val dedicatedResolved = resolveEmbeddedLyrics(
                rawProperties = mapOf("TTMLLYRICS" to listOf(minimalRichTtml)),
                standardLyrics = null
            )
            val dedicatedSel = AudioTagInfo(
                ttmlLyrics = dedicatedResolved.ttmlLyrics,
                customTags = mapOf("TTMLLYRICS" to listOf(minimalRichTtml))
            ).withResolvedEmbeddedLyrics(dedicatedResolved).embeddedLyricsSelection(preferTtml = true)!!
            assertEquals(EmbeddedLyricOrigin.DEDICATED_TAG, dedicatedSel.origin)
            val dedicatedSource = LyricSource.EmbeddedTag(
                songPath = "/music/song.flac",
                tagKey = dedicatedSel.tagKey ?: "TTMLLYRICS",
                valueIndex = dedicatedSel.valueIndex,
                isDedicatedTtmlKey = true,
                contentDigest = LyricDocumentLoader.sha256Hex(dedicatedSel.content)
            )
            val dedicatedLoaded = LyricDocumentLoader.load(dedicatedSel.content, dedicatedSource)!!

            // 3. Ordinary embedded tag (LYRICS)
            val standardResolved = resolveEmbeddedLyrics(
                rawProperties = mapOf("LYRICS" to listOf(minimalRichTtml)),
                standardLyrics = minimalRichTtml
            )
            val standardSel = AudioTagInfo(
                ttmlLyrics = standardResolved.ttmlLyrics,
                customTags = mapOf("LYRICS" to listOf(minimalRichTtml))
            ).withResolvedEmbeddedLyrics(standardResolved).embeddedLyricsSelection(preferTtml = true)!!
            assertEquals(EmbeddedLyricOrigin.STANDARD_TAG, standardSel.origin)
            val standardSource = LyricSource.EmbeddedTag(
                songPath = "/music/song.flac",
                tagKey = standardSel.tagKey ?: "LYRICS",
                valueIndex = standardSel.valueIndex,
                isDedicatedTtmlKey = false,
                contentDigest = LyricDocumentLoader.sha256Hex(standardSel.content)
            )
            val standardLoaded = LyricDocumentLoader.load(standardSel.content, standardSource)!!

            // 4. Simulated MP4 STPP via Mp4StppLyricsReader
            val stppExtracted = Mp4StppLyricsReader.read(m4aFile)
            assertEquals(minimalRichTtml, stppExtracted)
            val stppResolved = resolveEmbeddedLyrics(
                rawProperties = emptyMap(),
                standardLyrics = null,
                readStppFallback = { Mp4StppLyricsReader.read(m4aFile) }
            )
            val stppSel = AudioTagInfo(ttmlLyrics = stppResolved.ttmlLyrics)
                .withResolvedEmbeddedLyrics(stppResolved)
                .embeddedLyricsSelection(preferTtml = true)!!
            assertEquals(EmbeddedLyricOrigin.STPP, stppSel.origin)
            val stppSource = LyricSource.EmbeddedStpp(
                songPath = m4aFile.absolutePath,
                contentDigest = LyricDocumentLoader.sha256Hex(stppSel.content)
            )
            val stppLoaded = LyricDocumentLoader.load(stppSel.content, stppSource)!!

            val allLoaded = listOf(externalLoaded, dedicatedLoaded, standardLoaded, stppLoaded)
            assertEquals(4, allLoaded.map { it.source }.distinct().size)
            assertFalse(externalLoaded.source.isReadOnly)
            assertFalse(dedicatedLoaded.source.isReadOnly)
            assertFalse(standardLoaded.source.isReadOnly)
            assertTrue(stppLoaded.source.isReadOnly)

            val ref = externalLoaded.document
            allLoaded.drop(1).forEach { other ->
                assertTrue(LyricDocumentSemantics.areSemanticallyEqual(ref, other.document))
            }

            // Explicit field verification on lines, timings, backgrounds, translations, transliterations, Ruby
            allLoaded.forEach { loaded ->
                val line = loaded.document.lines.single()
                assertEquals(1_000L, line.startMs)
                assertEquals(4_500L, line.endMs)
                val primary = line.primary!!
                assertEquals("夏の夜空に花火", primary.fullText())
                assertEquals(3, primary.units.count { it.rubies.isNotEmpty() })
                assertEquals(listOf("なつ", "よぞら", "はなび"), primary.units.flatMap { it.rubies }.map { it.text })
                assertEquals("在夏日夜空绽放的花火", primary.translations.single().fullText())
                assertEquals("natsunoyozoranihanabi", primary.transliterations.single().fullText())
                assertEquals(5, primary.transliterations.single().parts.size)
                assertEquals(2, line.backgrounds.size)
                assertEquals(listOf("(la la)", "(ah ah)"), line.backgrounds.map { it.fullText() })
                assertEquals(listOf(3_300L, 3_900L), line.backgrounds.map { it.startMs })
                assertEquals(listOf(3_800L, 4_400L), line.backgrounds.map { it.endMs })
                assertEquals("（第一和声译文）", line.backgrounds[0].translations.single().fullText())
                assertEquals("（第二和声译文）", line.backgrounds[1].translations.single().fullText())
            }
        } finally {
            ttmlFile.delete()
            m4aFile.delete()
        }
    }

    @Test
    fun ignoreHeaderTagsBlacklistAndPlaybackOffsetDoNotAlterSameFormatExport() {
        val rawElrc = """
            [offset:150]
            [00:01.00][kana:foo] bar
            [00:02.00]作词：Alice
            [00:03.00]<00:03.00>Hello<00:04.00> <00:04.20>world<00:05.00>
        """.trimIndent()
        val loadedElrc = LyricDocumentLoader.load(
            rawElrc,
            LyricSource.ExternalFile("/music/display_iso.lrc", "display_iso.lrc")
        )!!

        // Display pipeline applies ignoreHeaderTags, blacklist/hideExtraInfo, and user offset
        val projectedElrc = LegacyLyricsProjection.toLegacyResult(loadedElrc.document, ignoreHeaderTags = true)!!
        val displayedElrc = projectedElrc.lyrics
            .filterBlacklistedLyricLines(listOf(LyricBlacklistRule("Alice")), hideExtraInfo = true)
            .shiftedBy(500L)
        assertEquals(1, displayedElrc.size)
        assertEquals("Hello world", displayedElrc.single().text)
        // 3000ms file time - 150ms file offset + 500ms user offset = 3350ms
        assertEquals(3_350L, displayedElrc.single().timeMs)

        // Same-format export operates strictly on file-timeline LyricDocument
        val elrcCopyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedElrc,
                revision = 0L,
                original = loadedElrc.document,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.Ready
        val rereadElrc = (LrcDocumentReader.read(elrcCopyPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals(150L, rereadElrc.fileOffsetMs)
        assertEquals(
            listOf("[kana:foo] bar", "作词：Alice", "Hello world"),
            rereadElrc.lines.map { it.primary?.fullText() }
        )
        assertEquals(listOf(1_000L, 2_000L, 3_000L), rereadElrc.lines.map { it.startMs })

        // Same isolation check for TTML
        val rawTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:amll="http://www.example.com/ns/amll" itunes:timing="Word" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><amll:meta key="offset" value="150"/></metadata></head>
              <body><div>
                <p begin="00:02.000" end="00:03.000">作词：Alice</p>
                <p begin="00:03.000" end="00:05.000"><span begin="00:03.000" end="00:04.000">Hello</span> <span begin="00:04.200" end="00:05.000">world</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val loadedTtml = TtmlReader.read(
            rawTtml,
            LyricSource.ExternalFile("/music/display_iso.ttml", "display_iso.ttml")
        )!!
        val displayedTtml = LegacyLyricsProjection.toLegacyResult(loadedTtml.document, ignoreHeaderTags = true)!!
            .lyrics
            .filterBlacklistedLyricLines(listOf(LyricBlacklistRule("Alice")), hideExtraInfo = true)
            .shiftedBy(500L)
        assertEquals(1, displayedTtml.size)
        assertEquals(3_350L, displayedTtml.single().timeMs)

        val ttmlCopyPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loadedTtml,
                revision = 0L,
                original = loadedTtml.document,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.Ready
        val rereadTtml = TtmlReader.read(ttmlCopyPlan.output.text)!!.document
        assertEquals(150L, rereadTtml.fileOffsetMs)
        assertEquals(listOf("作词：Alice", "Hello world"), rereadTtml.lines.map { it.primary?.fullText() })
        assertEquals(listOf(2_000L, 3_000L), rereadTtml.lines.map { it.startMs })
    }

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
            val legacy = LegacyLyricsProjection.toLegacyResult(loaded.document)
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
        assertNull(LegacyLyricsProjection.toLegacyResult(LyricDocumentLoader.load(unplayableLrc, LyricSource.InMemory)!!.document))
        assertFalse(LyricDocumentLoader.load(unplayableTtml, LyricSource.InMemory)!!.document.isPlayable())
        assertNull(LegacyLyricsProjection.toLegacyResult(LyricDocumentLoader.load(unplayableTtml, LyricSource.InMemory)!!.document))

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
    fun issue850RubyAndTransliterationCoexistenceRoundTripsInTtmlAndDegradesWithExplicitLosses() {
        val loaded = TtmlReader.read(
            minimalRichTtml,
            LyricSource.ExternalFile("/music/issue850.ttml", "issue850.ttml")
        )!!

        // 1. TTML round-trip preserves both Ruby and transliteration
        val ttmlPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 0L,
                original = loaded.document,
                intent = ExportIntent.ExportCopy(ExportFormat.TTML),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.Ready
        val rereadTtml = TtmlReader.read(ttmlPlan.output.text)!!.document
        assertTrue(LyricDocumentSemantics.areSemanticallyEqual(loaded.document, rereadTtml))
        val roundTrippedPrimary = rereadTtml.lines.single().primary!!
        assertEquals("夏の夜空に花火", roundTrippedPrimary.fullText())
        assertEquals(3, roundTrippedPrimary.units.count { it.rubies.isNotEmpty() })
        assertEquals(listOf("なつ", "よぞら", "はなび"), roundTrippedPrimary.units.flatMap { it.rubies }.map { it.text })
        assertEquals("natsunoyozoranihanabi", roundTrippedPrimary.transliterations.single().fullText())

        // 2. ELRC degradation preserves base text without Ruby leakage and reports omitted Ruby + transliteration
        val elrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.ELRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.FORMAT_HAS_LOSS, elrcPlan.reason)
        assertTrue(elrcPlan.impact.items.any { it.detail == ExportLossDetail.RUBY })
        assertTrue(elrcPlan.impact.items.any { it.detail == ExportLossDetail.TRANSLITERATION })
        val rereadElrc = (LrcDocumentReader.read(elrcPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertEquals("夏の夜空に花火", rereadElrc.lines[0].primary?.fullText())
        assertFalse(elrcPlan.output.text.contains("なつ"))
        assertFalse(elrcPlan.output.text.contains("natsunoyozoranihanabi"))

        // 3. LRC degradation preserves base text and reports omitted Ruby + transliteration
        val lrcPlan = ExportPlanner.planExport(
            ExportRequest(
                lyrics = loaded,
                revision = 1L,
                original = null,
                intent = ExportIntent.ExportCopy(ExportFormat.LRC),
                destination = TargetState.NewCopyTarget
            )
        ) as ExportPlan.OfferCopy
        assertEquals(CopyReason.FORMAT_HAS_LOSS, lrcPlan.reason)
        assertTrue(lrcPlan.impact.items.any { it.detail == ExportLossDetail.RUBY })
        assertTrue(lrcPlan.impact.items.any { it.detail == ExportLossDetail.TRANSLITERATION })
        val rereadLrc = (LrcDocumentReader.read(lrcPlan.output.text) as LrcReadOutcome.Parsed).loaded.document
        assertTrue(rereadLrc.lines.any { it.primary?.fullText() == "夏の夜空に花火" })
        assertFalse(lrcPlan.output.text.contains("なつ"))
        assertFalse(lrcPlan.output.text.contains("natsunoyozoranihanabi"))
    }

    private fun buildMinimalMp4WithStpp(payload: ByteArray): ByteArray {
        fun int32(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
        fun short16(v: Int): ByteArray = ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort(v.toShort()).array()
        fun box(type: String, body: ByteArray): ByteArray =
            int32(8 + body.size) + type.toByteArray(StandardCharsets.ISO_8859_1) + body
        fun fullBox(flags: Int = 0): ByteArray = byteArrayOf(
            0,
            ((flags shr 16) and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            (flags and 0xFF).toByte()
        )

        val ftyp = box("ftyp", "M4A ".toByteArray() + int32(0) + "M4A isom".toByteArray())
        val mdat = box("mdat", payload)
        val sampleOffset = ftyp.size + 8

        val tkhd = box("tkhd", fullBox(7) + int32(0) + int32(0) + int32(2) + int32(0) + int32(1000) + ByteArray(60))
        val stppEntry = ByteArray(6) + short16(1) + "http://www.w3.org/ns/ttml".toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0, 0, 0)
        val stsd = box("stsd", fullBox() + int32(1) + box("stpp", stppEntry))
        val stsc = box("stsc", fullBox() + int32(1) + int32(1) + int32(1) + int32(1))
        val stsz = box("stsz", fullBox() + int32(0) + int32(1) + int32(payload.size))
        val stco = box("stco", fullBox() + int32(1) + int32(sampleOffset))
        val stbl = box("stbl", stsd + stsc + stsz + stco)
        val minf = box("minf", stbl)
        val hdlr = box("hdlr", fullBox() + int32(0) + "subt".toByteArray() + ByteArray(12) + "TTML\u0000".toByteArray())
        val mdia = box("mdia", hdlr + minf)
        val trak = box("trak", tkhd + mdia)
        val moov = box("moov", trak)

        return ByteArrayOutputStream().apply {
            write(ftyp)
            write(mdat)
            write(moov)
        }.toByteArray()
    }

    @Test
    fun unplayableSameBasenameLrcDoesNotBlockPlayableElrcCandidate() {
        val tempDir = java.nio.file.Files.createTempDirectory("phase5-external-fallback").toFile()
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
            val projected = LegacyLyricsProjection.toLegacyResult(selected.document)!!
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
