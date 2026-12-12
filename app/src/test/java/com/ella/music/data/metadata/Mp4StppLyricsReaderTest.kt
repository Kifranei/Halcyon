package com.ella.music.data.metadata

import com.ella.music.data.model.SongTagInfo
import com.ella.music.data.model.hasLyricMetadata
import com.ella.music.data.model.hasTtmlLyricMetadata
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4StppLyricsReaderTest {
    private val sampleTtml =
        """<?xml version="1.0" encoding="utf-8"?><tt xmlns="http://www.w3.org/ns/ttml"><body><p begin="00:01.000" end="00:03.000">Hello STPP</p></body></tt>"""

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

    private data class TrackSpec(
        val payload: ByteArray,
        val enabled: Boolean = true,
        val namespace: String = "http://www.w3.org/ns/ttml",
        val sampleCount: Int = 1,
        val includeSubs: Boolean = false
    )

    private fun buildMp4WithStpp(
        tracks: List<TrackSpec>,
        useCo64: Boolean,
        moovFirst: Boolean,
        includeMvex: Boolean = false
    ): ByteArray {
        val ftyp = box("ftyp", "M4A ".toByteArray() + int32(0) + "M4A isom".toByteArray())
        val mdatPayloads = tracks.map { it.payload }
        val mdatBoxes = mdatPayloads.map { box("mdat", it) }

        fun buildMoov(sampleOffsets: List<Long>): ByteArray {
            val content = ByteArrayOutputStream()
            // Include a dummy audio track before subtitle tracks to mirror real M4A files.
            content.write(buildDummyAudioTrack())
            tracks.forEachIndexed { index, spec ->
                content.write(buildStppTrack(spec, sampleOffsets[index], trackId = index + 2, useCo64 = useCo64))
            }
            if (includeMvex) {
                content.write(box("mvex", ByteArray(0)))
            }
            return box("moov", content.toByteArray())
        }

        return if (moovFirst) {
            // Two-pass sizing so chunk offsets point past ftyp + moov + each mdat header.
            val placeholderMoov = buildMoov(List(tracks.size) { 0L })
            val offsets = ArrayList<Long>(tracks.size)
            var cursor = ftyp.size.toLong() + placeholderMoov.size.toLong()
            for (mdat in mdatBoxes) {
                offsets.add(cursor + 8L)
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
                offsets.add(cursor + 8L)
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
        useCo64: Boolean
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
        val tkhd = box("tkhd", tkhdPayload)

        val stppEntry = box(
            "stpp",
            ByteArray(6) + short16(1) + spec.namespace.toByteArray(StandardCharsets.UTF_8) + byteArrayOf(0, 0, 0)
        )
        val stsd = box("stsd", fullBox(0, 0) + int32(1) + stppEntry)

        val stszPayload = ByteArrayOutputStream().apply {
            write(fullBox(0, 0))
            write(int32(0)) // per-sample sizes
            write(int32(spec.sampleCount))
            repeat(spec.sampleCount) { write(int32(spec.payload.size)) }
        }.toByteArray()
        val stsz = box("stsz", stszPayload)

        val chunkBox = if (useCo64) {
            box("co64", fullBox(0, 0) + int32(1) + int64(sampleOffset))
        } else {
            box("stco", fullBox(0, 0) + int32(1) + int32(sampleOffset.toInt()))
        }

        val stblContent = ByteArrayOutputStream().apply {
            write(stsd)
            write(stsz)
            write(chunkBox)
            if (spec.includeSubs) {
                write(box("subs", fullBox(0, 0) + int32(0)))
            }
        }.toByteArray()

        val stbl = box("stbl", stblContent)
        val minf = box("minf", stbl)
        val hdlr = box("hdlr", fullBox(0, 0) + int32(0) + "subt".toByteArray() + ByteArray(12) + "TTML\u0000".toByteArray())
        val mdia = box("mdia", hdlr + minf)
        return box("trak", tkhd + mdia)
    }

    private fun box(type: String, payload: ByteArray): ByteArray =
        int32(8 + payload.size) + type.toByteArray(StandardCharsets.ISO_8859_1) + payload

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
