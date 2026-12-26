package com.ella.music.data.metadata
import com.ella.music.data.lyrics.loadAndProjectTtml

import com.ella.music.data.model.SongTagInfo
import com.ella.music.data.model.hasLyricMetadata
import com.ella.music.data.model.hasTtmlLyricMetadata
import com.ella.music.data.repository.embeddedLyricsContent
import com.ella.music.data.repository.looksLikeTtmlLyrics
import com.ella.music.data.repository.toSongTagInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4StppLyricsReaderTest {
    private val sampleTtml =
        """<?xml version="1.0" encoding="utf-8"?><tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="00:01.000" end="00:03.000">Hello STPP</p></body></tt>"""
    private val fallbackTtml =
        """<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="00:02.000" end="00:04.000">Valid Fallback</p></body></tt>"""

    // --- Core container layout tests ---

    @Test
    fun readsTrailingMoovWithCo64Layout() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun readsFaststartLeadingMoovWithStcoLayout() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = false,
            moovFirst = true
        )
        withTempFile(bytes, ".mp4") { file ->
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun readsUniformStszSizeAnd64BitExtendedSizeBoxes() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(
                TrackSpec(
                    payload = sampleTtml.toByteArray(StandardCharsets.UTF_8),
                    uniformSampleSize = true
                )
            ),
            useCo64 = false,
            moovFirst = false,
            useExtendedSizeBoxes = true
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun stripsUtf8BomFromStppSample() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = bom + sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun prefersEnabledTrackWithTtmlNamespaceOverDisabledOrGenericTrack() {
        val disabledTtml = """<tt><body><p begin="1s">Disabled</p></body></tt>"""
        val genericNsTtml = """<tt><body><p begin="1s">GenericNS</p></body></tt>"""
        val preferredTtml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="1s">Preferred</p></body></tt>"""

        val bytes = buildMp4WithStpp(
            tracks = listOf(
                TrackSpec(payload = disabledTtml.toByteArray(), enabled = false, namespace = "http://www.w3.org/ns/ttml"),
                TrackSpec(payload = genericNsTtml.toByteArray(), enabled = true, namespace = "urn:example:custom"),
                TrackSpec(payload = preferredTtml.toByteArray(), enabled = true, namespace = "http://www.w3.org/ns/ttml")
            ),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(preferredTtml, Mp4StppLyricsReader.read(file))
        }
    }

    // --- Invalid candidate must not shadow valid track ---

    @Test
    fun invalidFirstTrackCandidatesFallBackToSecondValidTrack() {
        val invalidPayloads = listOf(
            "<ttx>no</ttx>".toByteArray(),
            "<tt><body></tt>".toByteArray(),
            "<tt></tt>".toByteArray(),
            "<tt><body><p>   </p></body></tt>".toByteArray(),
            "<tt><head><p>Not in body</p></head><body/></tt>".toByteArray(),
            """<tt><head><p begin="1s">Timed outside body</p></head><body/></tt>""".toByteArray(),
            """<tt><body><p begin="1s">Truncated</p></body>""".toByteArray(),
            """<!DOCTYPE tt [<!ENTITY xxe "bad">]><tt><body><p>&xxe;</p></body></tt>""".toByteArray(),
            """<!DOCTYPE tt SYSTEM "file:///nonexistent-ttml.dtd"><tt><body><p begin="1s">External DTD</p></body></tt>""".toByteArray(),
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sampleTtml.toByteArray()
        )

        for (badPayload in invalidPayloads) {
            val dualTrack = buildMp4WithStpp(
                tracks = listOf(
                    TrackSpec(payload = badPayload),
                    TrackSpec(payload = fallbackTtml.toByteArray())
                ),
                useCo64 = true,
                moovFirst = false
            )
            withTempFile(dualTrack, ".m4a") { file ->
                assertEquals(fallbackTtml, Mp4StppLyricsReader.read(file))
            }

            val badOnly = buildMp4WithStpp(
                tracks = listOf(TrackSpec(payload = badPayload)),
                useCo64 = true,
                moovFirst = false
            )
            withTempFile(badOnly, ".m4a") { file ->
                assertNull(Mp4StppLyricsReader.read(file))
            }
        }
    }

    @Test
    fun ttmlValidationAgreesAcrossValidatorRepositoryUtilsAndParser() {
        val wrongRoot = """<ttx><body><p begin="1s">Not TTML</p></body></ttx>"""
        assertFalse(TtmlContentValidator.isValidTtmlLyrics(wrongRoot))
        assertFalse(wrongRoot.looksLikeTtmlLyrics())
        assertNull(loadAndProjectTtml(wrongRoot))

        val noBodyParagraph = """<tt><body></body></tt>"""
        assertFalse(TtmlContentValidator.isValidTtmlLyrics(noBodyParagraph))
        assertFalse(noBodyParagraph.looksLikeTtmlLyrics())
        assertNull(loadAndProjectTtml(noBodyParagraph))

        val namespacedNoDecl = """<tt itunes:timing="Line"><body><p begin="00:01.000">Hi</p></body></tt>"""
        assertTrue(TtmlContentValidator.isValidTtmlLyrics(namespacedNoDecl))
        assertTrue(namespacedNoDecl.looksLikeTtmlLyrics())
        assertNotNull(loadAndProjectTtml(namespacedNoDecl))
    }

    @Test
    fun prefixedTtmlRootSurvivesTrackSelectionAndPlaybackParsing() {
        val xml = """<x:tt xmlns:x="http://www.w3.org/ns/ttml"><x:body><x:p begin="1s">Hi</x:p></x:body></x:tt>"""
        val bytes = buildMp4WithStpp(listOf(TrackSpec(xml.toByteArray())), useCo64 = false, moovFirst = true)
        withTempFile(bytes, ".m4a") { file ->
            val extracted = Mp4StppLyricsReader.read(file)
            assertEquals(xml, extracted)
            assertEquals("Hi", loadAndProjectTtml(extracted!!)!!.lyrics.single().text)
        }
    }

    // --- stsc -> stsd sample description mapping & bounds ---

    @Test
    fun resolvesSecondStsdEntryByStscIndexAndUsesItsNamespaceForPriority() {
        val genericFirstTrack = """<tt><body><p begin="1s">GenericFirst</p></body></tt>"""
        val secondEntryTtml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="1s">SecondStsdEntry</p></body></tt>"""

        val bytes = buildMp4WithStpp(
            tracks = listOf(
                TrackSpec(
                    payload = genericFirstTrack.toByteArray(),
                    sampleDescriptions = listOf(SampleDescSpec("stpp", "urn:example:generic")),
                    stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 1, sampleDescriptionIndex = 1)
                ),
                TrackSpec(
                    payload = secondEntryTtml.toByteArray(),
                    sampleDescriptions = listOf(
                        SampleDescSpec("wvtt", ""),
                        SampleDescSpec("stpp", "http://www.w3.org/ns/ttml")
                    ),
                    stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 1, sampleDescriptionIndex = 2)
                )
            ),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(secondEntryTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun skipsStsdWithMoreDescriptionsThanDeclared() {
        val first = TrackSpec(
            payload = sampleTtml.toByteArray(),
            sampleDescriptions = listOf(SampleDescSpec(), SampleDescSpec("wvtt"))
        )
        val bytes = buildMp4WithStpp(
            listOf(first, TrackSpec(fallbackTtml.toByteArray())),
            useCo64 = true,
            moovFirst = false
        )
        // Keep the second description in the box but exclude it from entry_count.
        val countOffset = String(bytes, StandardCharsets.ISO_8859_1).indexOf("stsd") + 8
        val buffer = ByteBuffer.wrap(bytes)
        assertEquals(2, buffer.getInt(countOffset))
        buffer.putInt(countOffset, 1)
        withTempFile(bytes, ".m4a") { assertEquals(fallbackTtml, Mp4StppLyricsReader.read(it)) }
    }

    @Test
    fun skipsTrackWhenStscReferencesNonStppEvenIfUnreferencedStppAndTtmlPayloadExist() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(
                TrackSpec(
                    payload = sampleTtml.toByteArray(),
                    sampleDescriptions = listOf(
                        SampleDescSpec("stpp", "http://www.w3.org/ns/ttml"),
                        SampleDescSpec("tx3g", "")
                    ),
                    stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 1, sampleDescriptionIndex = 2)
                )
            ),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun skipsInvalidStscOrChunkCountAndFallsBackToSubsequentValidTrack() {
        val badTracks = listOf(
            // Missing stsc
            TrackSpec(payload = sampleTtml.toByteArray(), stsc = StscSpec.Missing),
            // Truncated stsc
            TrackSpec(payload = sampleTtml.toByteArray(), stsc = StscSpec.Truncated),
            // sample_description_index = 0
            TrackSpec(
                payload = sampleTtml.toByteArray(),
                stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 1, sampleDescriptionIndex = 0)
            ),
            // sample_description_index out of bounds
            TrackSpec(
                payload = sampleTtml.toByteArray(),
                stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 1, sampleDescriptionIndex = 2)
            ),
            // first_chunk != 1
            TrackSpec(
                payload = sampleTtml.toByteArray(),
                stsc = StscSpec.Single(firstChunk = 2, samplesPerChunk = 1, sampleDescriptionIndex = 1)
            ),
            // samples_per_chunk != 1
            TrackSpec(
                payload = sampleTtml.toByteArray(),
                stsc = StscSpec.Single(firstChunk = 1, samplesPerChunk = 2, sampleDescriptionIndex = 1)
            ),
            // chunk count > 1 in stco/co64
            TrackSpec(payload = sampleTtml.toByteArray(), chunkEntryCount = 2)
        )

        for (badTrack in badTracks) {
            val bytes = buildMp4WithStpp(
                tracks = listOf(badTrack, TrackSpec(payload = fallbackTtml.toByteArray())),
                useCo64 = true,
                moovFirst = false
            )
            withTempFile(bytes, ".m4a") { file ->
                assertEquals(fallbackTtml, Mp4StppLyricsReader.read(file))
            }
        }
    }

    @Test
    fun skipsSampleOutsideMdatOrSpanningBoundaryOrOverflowOffsetOrExceedingSizeLimit() {
        val payloadBytes = sampleTtml.toByteArray()
        val invalidOffsetTracks = listOf(
            // Points to offset 0 (inside ftyp, outside mdat)
            TrackSpec(payload = payloadBytes, overrideSampleOffset = 0L),
            // Spans past end of mdat
            TrackSpec(payload = payloadBytes, overrideSampleSize = payloadBytes.size + 4),
            // Offset overflow (Long.MAX_VALUE - 4 + payloadSize overflows signed Long)
            TrackSpec(payload = payloadBytes, overrideSampleOffset = Long.MAX_VALUE - 4L),
            // Sample size > 4 MiB limit
            TrackSpec(payload = payloadBytes, overrideSampleSize = 4 * 1024 * 1024 + 1)
        )

        for (badTrack in invalidOffsetTracks) {
            val bytes = buildMp4WithStpp(
                tracks = listOf(badTrack),
                useCo64 = true,
                moovFirst = false
            )
            withTempFile(bytes, ".m4a") { file ->
                assertNull(Mp4StppLyricsReader.read(file))
            }
        }
    }

    @Test
    fun skipsMultiSampleTrackAndFallsBackToValidSingleSampleTrack() {
        val validTtml = """<tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="2s">Fallback</p></body></tt>"""
        val bytes = buildMp4WithStpp(
            tracks = listOf(
                TrackSpec(payload = sampleTtml.toByteArray(), sampleCount = 2),
                TrackSpec(payload = validTtml.toByteArray(), sampleCount = 1)
            ),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertEquals(validTtml, Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun returnsNullForMultiSampleOnlyOrSubsOrFragmentedMp4() {
        val multiSample = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(), sampleCount = 2)),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(multiSample, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }

        val withSubs = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(), includeSubs = true)),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(withSubs, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }

        val fragmented = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray())),
            useCo64 = true,
            moovFirst = false,
            includeMvex = true
        )
        withTempFile(fragmented, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }
    }

    // --- Tag priority, fallback on corruption, LRC coexistence & library filters ---

    @Test
    fun untimedDedicatedTagFallsBackToPlayableStpp() {
        val tag = "<tt><body><p>Untimed</p></body></tt>"
        var reads = 0
        val result = resolveEmbeddedLyrics(mapOf("TTMLLYRIC" to listOf(tag)), null) {
            reads++
            sampleTtml
        }
        assertEquals(1, reads)
        assertEquals(sampleTtml, result.ttmlLyrics)
        val line = loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single()
        assertEquals("Hello STPP", line.text)
        assertEquals(1000L, line.timeMs)
    }

    @Test
    fun timedChildSpanKeepsDedicatedTagAheadOfStpp() {
        for (begin in listOf("", " begin=\"invalid\"")) {
            val tag = """<tt><body><p$begin><span begin="2s">Child</span></p></body></tt>"""
            val result = resolveEmbeddedLyrics(mapOf("TTMLLYRIC" to listOf(tag)), null) {
                error("Playable tag must skip STPP")
            }
            assertEquals(tag, result.ttmlLyrics)
            val line = loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single()
            assertEquals("Child", line.text)
            assertEquals(2000L, line.timeMs)
        }
    }

    @Test
    fun untimedDedicatedTagFallsBackToStandardTtmlWithoutReadingStpp() {
        val result = resolveEmbeddedLyrics(
            mapOf(
                "TTMLLYRIC" to listOf("<tt><body><p>Untimed</p></body></tt>"),
                "LYRICS" to listOf(sampleTtml)
            ),
            null
        ) { error("Playable standard tag must skip STPP") }
        assertNull(result.lyrics)
        assertEquals(sampleTtml, result.ttmlLyrics)
        assertEquals(1000L, loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single().timeMs)
    }

    @Test
    fun untimedStandardTtmlDoesNotReplaceLrcWhenFallingBackToStpp() {
        val untimed = "<tt><body><p>Untimed</p></body></tt>"
        val lrc = "[00:01.00]Plain LRC"
        for (values in listOf(listOf(untimed, lrc), listOf(lrc, untimed))) {
            var reads = 0
            val result = resolveEmbeddedLyrics(mapOf("LYRICS" to values), untimed) {
                reads++
                sampleTtml
            }
            assertEquals(1, reads)
            assertEquals(lrc, result.lyrics)
            assertEquals(sampleTtml, result.ttmlLyrics)
            assertEquals(1000L, loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single().timeMs)
        }
    }

    @Test
    fun unplayablePrefilledTtmlDoesNotShadowPlayableTags() {
        val result = resolveEmbeddedLyrics(
            mapOf("TTMLLYRIC" to listOf(sampleTtml)),
            null,
            ttmlLyrics = "<tt><body><p>Untimed</p></body></tt>"
        ) { error("Playable tag must skip STPP") }
        assertEquals(sampleTtml, result.ttmlLyrics)
        assertEquals(1000L, loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single().timeMs)
    }

    @Test
    fun resolvedLyricsAreReusedButCopiesValidateTheirOwnCandidates() {
        val result = resolveEmbeddedLyrics(mapOf("TTMLLYRIC" to listOf(sampleTtml)), null)
        val info = AudioTagInfo(lyrics = result.lyrics, ttmlLyrics = result.ttmlLyrics)
            .withResolvedEmbeddedLyrics(result)
        assertTrue(result === info.embeddedLyrics)
        assertEquals(sampleTtml, info.embeddedLyricsContent(true))

        val edited = info.copy(ttmlLyrics = "<tt><body><p>Untimed edit</p></body></tt>")
        assertNull(edited.embeddedLyricsContent(true))
        assertFalse(edited.toSongTagInfo().hasLyricMetadata())
        assertFalse(edited.toSongTagInfo().hasTtmlLyricMetadata())
        assertEquals(sampleTtml, info.embeddedLyricsContent(true))
    }

    @Test
    fun unplayableDedicatedValuesDoNotShadowLaterPlayableValue() {
        val result = resolveEmbeddedLyrics(
            mapOf("TTMLLYRIC" to listOf(
                "<tt><body><p>Untimed</p></body></tt>",
                """<tt><body><p begin="invalid">Invalid time</p></body></tt>""",
                sampleTtml
            )),
            null
        ) { error("Playable tag must skip STPP") }
        assertEquals(sampleTtml, result.ttmlLyrics)
        assertEquals(1000L, loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single().timeMs)
    }

    @Test
    fun unplayableFirstTrackFallsBackWithinActualTrackLoop() {
        val unplayable = listOf(
            "<tt><body><p>Untimed</p></body></tt>",
            """<tt><body><p begin="invalid">Invalid time</p></body></tt>""",
            """<tt><body><p begin="1s"><span ttm:role="x-translation">Translation only</span></p></body></tt>"""
        )
        for (payload in unplayable) {
            for (moovFirst in listOf(false, true)) {
                val bytes = buildMp4WithStpp(
                    listOf(TrackSpec(payload.toByteArray()), TrackSpec(fallbackTtml.toByteArray())),
                    useCo64 = !moovFirst,
                    moovFirst = moovFirst
                )
                withTempFile(bytes, ".m4a") { file ->
                    val result = Mp4StppLyricsReader.read(file)
                    assertEquals(fallbackTtml, result)
                    val line = loadAndProjectTtml(result!!)!!.lyrics.single()
                    assertEquals("Valid Fallback", line.text)
                    assertEquals(2000L, line.timeMs)
                }
            }
        }
    }

    @Test
    fun allUnplayableCandidatesReturnNoLyricsOrLibraryFilterHits() {
        val untimed = "<tt><body><p>Untimed</p></body></tt>"
        val invalidTime = """<tt><body><p begin="invalid">Invalid time</p></body></tt>"""
        val bytes = buildMp4WithStpp(
            listOf(TrackSpec(untimed.toByteArray()), TrackSpec(invalidTime.toByteArray())),
            useCo64 = true,
            moovFirst = false
        )
        val tags = mapOf("TTMLLYRIC" to listOf(untimed), "LYRICS" to listOf(invalidTime))
        withTempFile(bytes, ".m4a") { file ->
            var reads = 0
            val result = resolveEmbeddedLyrics(tags, invalidTime, ttmlLyrics = untimed) {
                reads++
                Mp4StppLyricsReader.read(file)
            }
            assertEquals(1, reads)
            assertNull(result.ttmlLyrics)
            assertNull(result.lyrics)
        }
        val info = AudioTagInfo(lyrics = invalidTime, ttmlLyrics = untimed, customTags = tags)
        assertNull(info.embeddedLyricsContent(false))
        assertNull(info.embeddedLyricsContent(true))
        assertFalse(info.toSongTagInfo().hasLyricMetadata())
        assertFalse(info.toSongTagInfo().hasTtmlLyricMetadata())
        for (xml in listOf(untimed, invalidTime)) {
            assertFalse(TtmlContentValidator.isValidTtmlLyrics(xml))
            assertFalse(xml.looksLikeTtmlLyrics())
            assertNull(loadAndProjectTtml(xml))
        }
    }

    @Test
    fun partiallyPlayableDocumentIsPreservedWithoutStppFallback() {
        val tag = """<tt><body><p>Untimed</p><p begin="3s">Playable</p></body></tt>"""
        val result = resolveEmbeddedLyrics(mapOf("TTMLLYRIC" to listOf(tag)), null) {
            error("Partially playable tag must skip STPP")
        }
        assertEquals(tag, result.ttmlLyrics)
        val line = loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single()
        assertEquals("Playable", line.text)
        assertEquals(3000L, line.timeMs)
    }

    @Test
    fun timedBackgroundKeepsDocumentPlayableWithoutParagraphBegin() {
        val tag = """<tt><body><p><span ttm:role="x-bg"><span begin="4s" end="5s">Background</span></span></p></body></tt>"""
        val result = resolveEmbeddedLyrics(mapOf("TTMLLYRIC" to listOf(tag)), null) {
            error("Timed background must skip STPP")
        }
        assertEquals(tag, result.ttmlLyrics)
        val line = loadAndProjectTtml(result.ttmlLyrics!!)!!.lyrics.single()
        assertTrue(line.isBackground); assertEquals("Background", line.text)
        assertEquals(4000L, line.timeMs)
    }

    @Test
    fun ttmlSourcePriorityFallsBackFromCorruptedDedicatedAndStandardTagsToStpp() {
        val dedicatedTtml = """<tt><body><p begin="1s">Dedicated</p></body></tt>"""
        val standardTtml = """<tt><body><p begin="1s">StandardTag</p></body></tt>"""
        val stppTtml = sampleTtml

        // 1. All three valid -> dedicated wins, STPP is not probed
        var stppCalls = 0
        val allValid = resolveEmbeddedLyrics(
            rawProperties = mapOf("TTMLLYRIC" to listOf(dedicatedTtml)),
            standardLyrics = standardTtml,
            readStppFallback = { stppCalls++; stppTtml }
        )
        assertEquals(dedicatedTtml, allValid.ttmlLyrics)
        assertNull(allValid.lyrics)
        assertEquals(0, stppCalls)

        // 2. Dedicated corrupted -> falls back to standard tag TTML, STPP still not probed
        stppCalls = 0
        val dedicatedBroken = resolveEmbeddedLyrics(
            rawProperties = mapOf("TTMLLYRIC" to listOf("<tt><body>broken")),
            standardLyrics = standardTtml,
            readStppFallback = { stppCalls++; stppTtml }
        )
        assertEquals(standardTtml, dedicatedBroken.ttmlLyrics)
        assertNull(dedicatedBroken.lyrics)
        assertEquals(0, stppCalls)

        // 3. Dedicated & standard TTML both corrupted -> falls back to STPP
        stppCalls = 0
        val bothBroken = resolveEmbeddedLyrics(
            rawProperties = mapOf("TTMLLYRIC" to listOf("<ttx>invalid</ttx>")),
            standardLyrics = "<tt></tt>",
            readStppFallback = { stppCalls++; stppTtml }
        )
        assertEquals(stppTtml, bothBroken.ttmlLyrics)
        assertEquals(1, stppCalls)
    }

    @Test
    fun searchesAllStandardTagsAndValuesBeforeProbingStpp() {
        val plain = "[00:01.00]hello"
        for (tags in listOf(
            mapOf("LYRICS" to listOf(plain), "USLT" to listOf(sampleTtml)),
            mapOf("LYRICS" to listOf("<tt></tt>", plain, sampleTtml)),
            mapOf("LYRICS" to listOf(sampleTtml, plain))
        )) {
            val resolved = resolveEmbeddedLyrics(tags, tags.getValue("LYRICS").joinToString("/")) {
                error("A valid TTML tag must suppress the STPP probe")
            }
            assertEquals(plain, resolved.lyrics)
            assertEquals(sampleTtml, resolved.ttmlLyrics)
            val info = AudioTagInfo(customTags = tags)
            assertEquals(plain, info.embeddedLyricsContent(false))
            assertEquals(sampleTtml, info.embeddedLyricsContent(true))
        }
    }

    @Test
    fun malformedStandardTtmlIsNotPlainLyricsOrASearchHit() {
        for (broken in listOf("<tt></tt>", "<tt><body>broken", "<?xml version='1.0'?><x:tt>")) {
            val tags = mapOf("LYRICS" to listOf(broken))
            val resolved = resolveEmbeddedLyrics(tags, broken) { sampleTtml }
            assertEquals(sampleTtml, resolved.ttmlLyrics)
            assertNull(resolved.lyrics)
            val info = AudioTagInfo(lyrics = broken, customTags = tags)
            assertNull(info.embeddedLyricsContent(false))
            assertNull(info.embeddedLyricsContent(true))
            assertFalse(info.toSongTagInfo().hasLyricMetadata())
            assertFalse(info.toSongTagInfo().hasTtmlLyricMetadata())
        }
    }

    @Test
    fun enhancedLrcStartingWithTimestampIsStillPlainLyrics() {
        val elrc = "<00:01.00>Some<00:02.00> lyrics"
        val resolved = resolveEmbeddedLyrics(emptyMap(), elrc) { sampleTtml }
        assertEquals(elrc, resolved.lyrics)
        assertEquals(sampleTtml, resolved.ttmlLyrics)
    }

    @Test
    fun plainLrcAndStppCoexistAndCanBothBeSelected() {
        val plainLrc = "[00:01.00]Hello Plain LRC"
        val resolved = resolveEmbeddedLyrics(
            rawProperties = emptyMap(),
            standardLyrics = plainLrc,
            readStppFallback = { sampleTtml }
        )
        assertEquals(plainLrc, resolved.lyrics)
        assertEquals(sampleTtml, resolved.ttmlLyrics)

        val tagInfo = AudioTagInfo(
            title = "Song Title",
            artist = "Song Artist",
            lyrics = resolved.lyrics,
            ttmlLyrics = resolved.ttmlLyrics
        )
        assertEquals(sampleTtml, tagInfo.embeddedLyricsContent(preferTtml = true))
        assertEquals(plainLrc, tagInfo.embeddedLyricsContent(preferTtml = false))
    }

    @Test
    fun corruptedTtmlTagDoesNotPolluteSongTagInfoOrBreakFiltersOrLoseMetadata() {
        val corrupted = "<tt><body>broken"
        val resolved = resolveEmbeddedLyrics(
            rawProperties = mapOf("TTMLLYRIC" to listOf(corrupted)),
            standardLyrics = null,
            readStppFallback = { null }
        )
        assertNull(resolved.ttmlLyrics)
        assertNull(resolved.lyrics)

        val audioTags = AudioTagInfo(
            title = "Keep Title",
            artist = "Keep Artist",
            lyrics = resolved.lyrics,
            ttmlLyrics = resolved.ttmlLyrics,
            customTags = mapOf("TTMLLYRIC" to listOf(corrupted))
        )
        val songTagInfo = audioTags.toSongTagInfo()
        assertEquals("Keep Title", songTagInfo.title)
        assertEquals("Keep Artist", songTagInfo.artist)
        assertEquals("", songTagInfo.ttmlLyrics)
        assertFalse(songTagInfo.hasTtmlLyricMetadata())
        assertFalse(songTagInfo.hasLyricMetadata())
        assertNull(audioTags.embeddedLyricsContent(preferTtml = true))
    }

    @Test
    fun stppOnlySongIsPlayableAndMatchesLyricAndTtmlLibraryFilters() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            val extracted = Mp4StppLyricsReader.read(file)
            assertEquals(sampleTtml, extracted)

            val parsed = loadAndProjectTtml(extracted!!)
            assertNotNull(parsed)
            assertEquals(1, parsed!!.lyrics.size)
            assertEquals("Hello STPP", parsed.lyrics.first().text)

            val audioTags = AudioTagInfo(title = "STPP Only", ttmlLyrics = extracted)
            val songTagInfo = audioTags.toSongTagInfo()
            assertTrue(songTagInfo.hasTtmlLyricMetadata())
            assertTrue(songTagInfo.hasLyricMetadata())
            assertEquals(sampleTtml, audioTags.embeddedLyricsContent(preferTtml = true))
        }
    }

    // --- Non-MP4 scan overhead, renamed files, short/non-seekable descriptors ---

    @Test
    fun nonMp4FormatsRejectOnHeaderProbeWithoutOpeningChannelOrDuplicatingFd() {
        val nonMp4Headers = listOf(
            "ID3\u0003\u0000\u0000\u0000\u0000".toByteArray(), // MP3 ID3v2
            "fLaC\u0000\u0000\u0000\u0022".toByteArray(),     // FLAC
            "OggS\u0000\u0002\u0000\u0000".toByteArray()      // OGG
        )
        for (headerBytes in nonMp4Headers) {
            var openCalls = 0
            val result = Mp4StppLyricsReader.readWithHeaderProbe(
                probeHeader = { dest ->
                    System.arraycopy(headerBytes, 0, dest, 0, 8)
                    true
                },
                openAndRead = {
                    openCalls++
                    sampleTtml
                }
            )
            assertNull(result)
            assertEquals(0, openCalls)
        }
    }

    @Test
    fun knownNonMp4MimeTypesSkipHeaderProbeCompletely() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = true,
            moovFirst = false
        )
        withTempFile(bytes, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file, mimeType = "audio/flac"))
            assertNull(Mp4StppLyricsReader.read(file, mimeType = "audio/mpeg"))
            assertNull(Mp4StppLyricsReader.read(file, mimeType = "audio/ogg"))
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file, mimeType = "audio/mp4"))
            assertEquals(sampleTtml, Mp4StppLyricsReader.read(file, mimeType = null))
        }
    }

    @Test
    fun renamedOrExtensionlessM4aStillReadsStppAndPreservesChannelPosition() {
        val bytes = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray(StandardCharsets.UTF_8))),
            useCo64 = true,
            moovFirst = false
        )
        for (suffix in listOf(".mp3", ".bin", "")) {
            withTempFile(bytes, suffix) { file ->
                assertEquals(sampleTtml, Mp4StppLyricsReader.read(file))
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(12L)
                    val channel = raf.channel
                    val probedHeader = ByteArray(8)
                    assertEquals(8, channel.read(ByteBuffer.wrap(probedHeader), 0L))
                    assertEquals(sampleTtml, Mp4StppLyricsReader.read(channel, probedFirstHeader = probedHeader))
                    // Positional reads must not alter the descriptor's current offset.
                    assertEquals(12L, channel.position())
                }
            }
        }
    }

    @Test
    fun shortFileAndNonSeekableDescriptorReturnNullWithoutThrowing() {
        var openCalls = 0
        val shortResult = Mp4StppLyricsReader.readWithHeaderProbe(
            probeHeader = { false },
            openAndRead = { openCalls++; sampleTtml }
        )
        assertNull(shortResult)
        assertEquals(0, openCalls)

        val nonSeekableResult = Mp4StppLyricsReader.readWithHeaderProbe(
            probeHeader = { throw IOException("ESPIPE: illegal seek") },
            openAndRead = { openCalls++; sampleTtml }
        )
        assertNull(nonSeekableResult)
        assertEquals(0, openCalls)

        withTempFile(ByteArray(4), ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun returnsNullForNonMp4OrTruncatedFile() {
        val flacHeader = "fLaC".toByteArray() + ByteArray(64)
        withTempFile(flacHeader, ".flac") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }

        val valid = buildMp4WithStpp(
            tracks = listOf(TrackSpec(payload = sampleTtml.toByteArray())),
            useCo64 = true,
            moovFirst = false
        )
        val truncated = valid.copyOf(valid.size / 2)
        withTempFile(truncated, ".m4a") { file ->
            assertNull(Mp4StppLyricsReader.read(file))
        }
    }

    @Test
    fun songTagInfoDetectsStppPopulatedTtmlLyricsWithoutCustomTag() {
        val stppOnly = SongTagInfo(ttmlLyrics = sampleTtml)
        assertTrue(stppOnly.hasTtmlLyricMetadata())
        assertTrue(stppOnly.hasLyricMetadata())

        val empty = SongTagInfo()
        assertFalse(empty.hasTtmlLyricMetadata())
        assertFalse(empty.hasLyricMetadata())
    }

    // --- Synthetic MP4 / STPP test builder ---

    private data class SampleDescSpec(
        val type: String = "stpp",
        val namespace: String = "http://www.w3.org/ns/ttml"
    )

    private sealed interface StscSpec {
        data class Single(
            val firstChunk: Int = 1,
            val samplesPerChunk: Int = 1,
            val sampleDescriptionIndex: Int = 1
        ) : StscSpec

        data object Missing : StscSpec
        data object Truncated : StscSpec
    }

    private data class TrackSpec(
        val payload: ByteArray,
        val enabled: Boolean = true,
        val namespace: String = "http://www.w3.org/ns/ttml",
        val sampleCount: Int = 1,
        val uniformSampleSize: Boolean = false,
        val includeSubs: Boolean = false,
        val sampleDescriptions: List<SampleDescSpec>? = null,
        val stsc: StscSpec = StscSpec.Single(),
        val chunkEntryCount: Int = 1,
        val overrideSampleOffset: Long? = null,
        val overrideSampleSize: Int? = null
    )

    private fun buildMp4WithStpp(
        tracks: List<TrackSpec>,
        useCo64: Boolean,
        moovFirst: Boolean,
        includeMvex: Boolean = false,
        useExtendedSizeBoxes: Boolean = false
    ): ByteArray {
        val boxFn: (String, ByteArray) -> ByteArray =
            if (useExtendedSizeBoxes) ::extendedBox else ::box
        val headerSize = if (useExtendedSizeBoxes) 16L else 8L

        val ftyp = boxFn("ftyp", "M4A ".toByteArray() + int32(0) + "M4A isom".toByteArray())
        val mdatBoxes = tracks.map { boxFn("mdat", it.payload) }

        fun buildMoov(sampleOffsets: List<Long>): ByteArray {
            val content = ByteArrayOutputStream()
            // Include a dummy audio track before subtitle tracks to mirror real M4A files.
            content.write(buildDummyAudioTrack())
            tracks.forEachIndexed { index, spec ->
                val effectiveOffset = spec.overrideSampleOffset ?: sampleOffsets[index]
                content.write(
                    buildStppTrack(
                        spec = spec,
                        sampleOffset = effectiveOffset,
                        trackId = index + 2,
                        useCo64 = useCo64,
                        boxFn = boxFn
                    )
                )
            }
            if (includeMvex) {
                content.write(boxFn("mvex", ByteArray(0)))
            }
            return boxFn("moov", content.toByteArray())
        }

        return if (moovFirst) {
            val placeholderMoov = buildMoov(List(tracks.size) { 0L })
            val offsets = ArrayList<Long>(tracks.size)
            var cursor = ftyp.size.toLong() + placeholderMoov.size.toLong()
            for (mdat in mdatBoxes) {
                offsets.add(cursor + headerSize)
                cursor += mdat.size.toLong()
            }
            val finalMoov = buildMoov(offsets)
            ByteArrayOutputStream().apply {
                write(ftyp)
                write(finalMoov)
                mdatBoxes.forEach { write(it) }
            }.toByteArray()
        } else {
            val offsets = ArrayList<Long>(tracks.size)
            var cursor = ftyp.size.toLong()
            for (mdat in mdatBoxes) {
                offsets.add(cursor + headerSize)
                cursor += mdat.size.toLong()
            }
            val finalMoov = buildMoov(offsets)
            ByteArrayOutputStream().apply {
                write(ftyp)
                mdatBoxes.forEach { write(it) }
                write(finalMoov)
            }.toByteArray()
        }
    }

    private fun buildDummyAudioTrack(): ByteArray {
        val tkhd = box("tkhd", fullBox(0, 7) + ByteArray(80))
        val hdlr = box("hdlr", fullBox(0, 0) + int32(0) + "soun".toByteArray() + ByteArray(12))
        val mdia = box("mdia", hdlr)
        return box("trak", tkhd + mdia)
    }

    private fun buildStppTrack(
        spec: TrackSpec,
        sampleOffset: Long,
        trackId: Int,
        useCo64: Boolean,
        boxFn: (String, ByteArray) -> ByteArray = ::box
    ): ByteArray {
        val tkhdFlags = if (spec.enabled) 7 else 0
        val tkhdPayload = ByteArrayOutputStream().apply {
            write(fullBox(0, tkhdFlags))
            write(int32(0)) // creation_time
            write(int32(0)) // modification_time
            write(int32(trackId))
            write(int32(0)) // reserved
            write(int32(1000)) // duration
            write(ByteArray(60))
        }.toByteArray()
        val tkhd = boxFn("tkhd", tkhdPayload)

        val descriptors = spec.sampleDescriptions ?: listOf(SampleDescSpec("stpp", spec.namespace))
        val stsdPayload = ByteArrayOutputStream().apply {
            write(fullBox(0, 0))
            write(int32(descriptors.size))
            for (desc in descriptors) {
                val entryPayload = if (desc.type == "stpp") {
                    ByteArray(6) + short16(1) + desc.namespace.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0, 0, 0)
                } else {
                    ByteArray(6) + short16(1) + ByteArray(8)
                }
                write(boxFn(desc.type, entryPayload))
            }
        }.toByteArray()
        val stsd = boxFn("stsd", stsdPayload)

        val effectiveSampleSize = spec.overrideSampleSize ?: spec.payload.size
        val stszPayload = ByteArrayOutputStream().apply {
            write(fullBox(0, 0))
            if (spec.uniformSampleSize) {
                write(int32(effectiveSampleSize))
                write(int32(spec.sampleCount))
            } else {
                write(int32(0)) // per-sample sizes
                write(int32(spec.sampleCount))
                repeat(spec.sampleCount) { write(int32(effectiveSampleSize)) }
            }
        }.toByteArray()
        val stsz = boxFn("stsz", stszPayload)

        val stscBox = when (val stscSpec = spec.stsc) {
            is StscSpec.Missing -> null
            is StscSpec.Truncated -> boxFn("stsc", fullBox(0, 0) + int32(1) + int32(1))
            is StscSpec.Single -> boxFn(
                "stsc",
                fullBox(0, 0) +
                    int32(1) +
                    int32(stscSpec.firstChunk) +
                    int32(stscSpec.samplesPerChunk) +
                    int32(stscSpec.sampleDescriptionIndex)
            )
        }

        val chunkBox = if (useCo64) {
            val payload = ByteArrayOutputStream().apply {
                write(fullBox(0, 0))
                write(int32(spec.chunkEntryCount))
                repeat(spec.chunkEntryCount) { write(int64(sampleOffset)) }
            }.toByteArray()
            boxFn("co64", payload)
        } else {
            val payload = ByteArrayOutputStream().apply {
                write(fullBox(0, 0))
                write(int32(spec.chunkEntryCount))
                repeat(spec.chunkEntryCount) { write(int32(sampleOffset.toInt())) }
            }.toByteArray()
            boxFn("stco", payload)
        }

        val stblContent = ByteArrayOutputStream().apply {
            write(stsd)
            stscBox?.let { write(it) }
            write(stsz)
            write(chunkBox)
            if (spec.includeSubs) {
                write(boxFn("subs", fullBox(0, 0) + int32(0)))
            }
        }.toByteArray()

        val stbl = boxFn("stbl", stblContent)
        val minf = boxFn("minf", stbl)
        val hdlr = boxFn("hdlr", fullBox(0, 0) + int32(0) + "subt".toByteArray() + ByteArray(12) + "TTML\u0000".toByteArray())
        val mdia = boxFn("mdia", hdlr + minf)
        return boxFn("trak", tkhd + mdia)
    }

    private fun box(type: String, payload: ByteArray): ByteArray =
        int32(8 + payload.size) + type.toByteArray(StandardCharsets.ISO_8859_1) + payload

    private fun extendedBox(type: String, payload: ByteArray): ByteArray =
        int32(1) + type.toByteArray(StandardCharsets.ISO_8859_1) + int64(16L + payload.size) + payload

    private fun fullBox(version: Int, flags: Int): ByteArray =
        byteArrayOf(
            version.toByte(),
            ((flags shr 16) and 0xFF).toByte(),
            ((flags shr 8) and 0xFF).toByte(),
            (flags and 0xFF).toByte()
        )

    private fun int32(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()

    private fun int64(value: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(value).array()

    private fun short16(value: Int): ByteArray =
        ByteBuffer.allocate(2).order(ByteOrder.BIG_ENDIAN).putShort(value.toShort()).array()

    private fun withTempFile(bytes: ByteArray, suffix: String, block: (File) -> Unit) {
        val file = File.createTempFile("halcyon-stpp-test", suffix)
        try {
            file.writeBytes(bytes)
            block(file)
        } finally {
            file.delete()
        }
    }
}
