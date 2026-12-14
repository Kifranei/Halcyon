package com.ella.music.data.metadata

import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Pure Kotlin reader for ISO/IEC 14496-30 (`subt`/`stpp`) embedded TTML lyric tracks in MP4/M4A
 * containers.
 *
 * TagLib only inspects `moov/udta/meta/ilst` tag atoms and ignores timed-text subtitle tracks.
 * This reader walks top-level ISO BMFF boxes using positional [FileChannel] reads (skipping
 * media payloads without loading them into memory), parses `moov` in memory, verifies `stsc` to
 * `stsd` sample-description mapping, and extracts the single-sample TTML payload from the
 * highest-priority valid `subt`/`stpp` track.
 */
object Mp4StppLyricsReader {
    private const val TAG = "Mp4StppLyricsReader"
    private const val HEADER_PROBE_BYTES = 8
    private const val MAX_MOOV_BYTES = 16L * 1024L * 1024L
    private const val MAX_SAMPLE_BYTES = 4L * 1024L * 1024L

    private val KNOWN_NON_MP4_MIME_TYPES = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/flac",
        "audio/x-flac",
        "audio/ogg",
        "application/ogg",
        "audio/opus",
        "audio/vorbis",
        "audio/wav",
        "audio/x-wav",
        "audio/vnd.wave",
        "audio/aiff",
        "audio/x-aiff",
        "audio/x-ms-wma",
        "audio/x-ape",
        "audio/x-wavpack",
        "audio/dsf",
        "audio/x-dsf",
        "audio/x-dff"
    )

    fun read(path: String, mimeType: String? = null): String? {
        if (isKnownNonMp4MimeType(mimeType)) return null
        return read(File(path))
    }

    fun read(file: File, mimeType: String? = null): String? {
        if (isKnownNonMp4MimeType(mimeType)) return null
        if (!file.exists() || !file.isFile || file.length() < 16L) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                read(raf.channel)
            }
        }.onFailure { error ->
            logDebug("Failed to read STPP lyrics from ${file.name}: ${error.message}")
        }.getOrNull()
    }

    fun read(pfd: ParcelFileDescriptor, mimeType: String? = null): String? {
        if (isKnownNonMp4MimeType(mimeType)) return null
        return runCatching {
            readWithHeaderProbe(
                probeHeader = { header -> preadFully(pfd.fileDescriptor, header, 0L) },
                openAndRead = { probedHeader ->
                    pfd.dup().use { dup ->
                        FileInputStream(dup.fileDescriptor).use { input ->
                            read(input.channel, probedFirstHeader = probedHeader)
                        }
                    }
                }
            )
        }.onFailure { error ->
            logDebug("Failed to read STPP lyrics from descriptor: ${error.message}")
        }.getOrNull()
    }

    internal fun isKnownNonMp4MimeType(mimeType: String?): Boolean {
        if (mimeType.isNullOrBlank()) return false
        val normalized = mimeType.substringBefore(';').trim().lowercase()
        return normalized in KNOWN_NON_MP4_MIME_TYPES
    }

    internal fun readWithHeaderProbe(
        probeHeader: (ByteArray) -> Boolean,
        openAndRead: (ByteArray) -> String?
    ): String? {
        val header = ByteArray(HEADER_PROBE_BYTES)
        val probed = runCatching { probeHeader(header) }.getOrDefault(false)
        if (!probed || !hasMp4HeaderSignature(header)) return null
        return openAndRead(header)
    }

    internal fun hasMp4HeaderSignature(header: ByteArray): Boolean {
        if (header.size < HEADER_PROBE_BYTES) return false
        val rawSize = readUInt32Be(header, 0)
        if (rawSize in 2L..7L) return false
        val firstBoxType = readFourCc(header, 4)
        return firstBoxType == "ftyp" || firstBoxType == "moov"
    }

    internal fun read(channel: FileChannel, probedFirstHeader: ByteArray? = null): String? {
        val fileSize = channel.size()
        if (fileSize < 16L) return null

        val firstHeader = if (probedFirstHeader != null) {
            if (!hasMp4HeaderSignature(probedFirstHeader)) return null
            probedFirstHeader
        } else {
            val header = ByteArray(HEADER_PROBE_BYTES)
            if (!readFully(channel, 0L, header)) return null
            if (!hasMp4HeaderSignature(header)) return null
            header
        }

        val topLevel = scanTopLevelBoxes(channel, fileSize, firstHeader) ?: return null
        val moovRange = topLevel.moov ?: return null
        val moovSize = moovRange.endExclusive - moovRange.start
        if (moovSize <= 0L || moovSize > MAX_MOOV_BYTES) return null

        val moovBytes = ByteArray(moovSize.toInt())
        if (!readFully(channel, moovRange.start, moovBytes)) return null

        val candidates = collectStppCandidates(moovBytes)
        if (candidates.isEmpty()) return null

        for (candidate in candidates) {
            if (candidate.sampleOffset < 0L ||
                candidate.sampleSize <= 0L ||
                candidate.sampleSize > MAX_SAMPLE_BYTES ||
                candidate.sampleSize > fileSize - candidate.sampleOffset
            ) {
                continue
            }
            val sampleEnd = candidate.sampleOffset + candidate.sampleSize
            if (topLevel.mdatRanges.none { candidate.sampleOffset >= it.start && sampleEnd <= it.endExclusive }) {
                continue
            }
            val sampleBytes = ByteArray(candidate.sampleSize.toInt())
            if (!readFully(channel, candidate.sampleOffset, sampleBytes)) continue
            val text = decodeUtf8StrippingBom(sampleBytes) ?: continue
            if (TtmlContentValidator.isValidTtmlLyrics(text)) return text
        }
        return null
    }

    private data class ByteRange(val start: Long, val endExclusive: Long)

    private data class TopLevelLayout(
        val moov: ByteRange?,
        val mdatRanges: List<ByteRange>
    )

    private data class MemoryBox(
        val type: String,
        val payloadStart: Int,
        val end: Int
    ) {
        val payloadSize: Int get() = end - payloadStart
    }

    private data class StppTrackCandidate(
        val order: Int,
        val enabled: Boolean,
        val hasTtmlNamespace: Boolean,
        val sampleOffset: Long,
        val sampleSize: Long
    )

    private fun preadFully(fd: FileDescriptor, destination: ByteArray, offset: Long): Boolean {
        var totalRead = 0
        while (totalRead < destination.size) {
            val read = Os.pread(
                fd,
                destination,
                totalRead,
                destination.size - totalRead,
                offset + totalRead
            )
            if (read <= 0) return false
            totalRead += read
        }
        return true
    }

    private fun scanTopLevelBoxes(
        channel: FileChannel,
        fileSize: Long,
        firstHeader: ByteArray
    ): TopLevelLayout? {
        var pos = 0L
        var moov: ByteRange? = null
        val mdatRanges = ArrayList<ByteRange>()
        val header = ByteArray(HEADER_PROBE_BYTES)
        val extSize = ByteArray(8)

        while (pos + 8L <= fileSize) {
            if (pos == 0L) {
                System.arraycopy(firstHeader, 0, header, 0, HEADER_PROBE_BYTES)
            } else if (!readFully(channel, pos, header)) {
                return null
            }
            val rawSize = readUInt32Be(header, 0)
            val type = readFourCc(header, 4)
            var headerSize = 8L
            val boxSize = when (rawSize) {
                1L -> {
                    if (pos + 16L > fileSize || !readFully(channel, pos + 8L, extSize)) return null
                    headerSize = 16L
                    readUInt64Be(extSize, 0).takeIf { it >= 16L } ?: return null
                }
                0L -> fileSize - pos
                else -> rawSize
            }
            if (boxSize < headerSize || boxSize > fileSize - pos) return null

            val payloadStart = pos + headerSize
            val boxEnd = pos + boxSize
            when (type) {
                "moof", "mfra" -> return null // Fragmented MP4 is not supported.
                "moov" -> if (moov == null) moov = ByteRange(payloadStart, boxEnd)
                "mdat" -> mdatRanges.add(ByteRange(payloadStart, boxEnd))
            }
            pos = boxEnd
        }

        return TopLevelLayout(moov = moov, mdatRanges = mdatRanges)
    }

    private fun collectStppCandidates(moov: ByteArray): List<StppTrackCandidate> {
        val topBoxes = parseChildBoxes(moov, 0, moov.size)
        if (topBoxes.any { it.type == "mvex" }) {
            // Fragmented MP4 movie extends box; sample tables in moov are incomplete.
            return emptyList()
        }

        val candidates = ArrayList<StppTrackCandidate>()
        var order = 0
        for (box in topBoxes) {
            if (box.type != "trak") continue
            parseStppTrack(moov, box, order)?.let { candidates.add(it) }
            order++
        }

        return candidates.sortedWith(
            compareByDescending<StppTrackCandidate> { it.enabled }
                .thenByDescending { it.hasTtmlNamespace }
                .thenBy { it.order }
        )
    }

    private fun parseStppTrack(moov: ByteArray, trak: MemoryBox, order: Int): StppTrackCandidate? {
        val trakChildren = parseChildBoxes(moov, trak.payloadStart, trak.end)
        val mdia = trakChildren.firstOrNull { it.type == "mdia" } ?: return null
        val mdiaChildren = parseChildBoxes(moov, mdia.payloadStart, mdia.end)

        val hdlr = mdiaChildren.firstOrNull { it.type == "hdlr" } ?: return null
        if (hdlr.payloadSize < 12 || readFourCc(moov, hdlr.payloadStart + 8) != "subt") {
            return null
        }

        val minf = mdiaChildren.firstOrNull { it.type == "minf" } ?: return null
        val stbl = parseChildBoxes(moov, minf.payloadStart, minf.end)
            .firstOrNull { it.type == "stbl" } ?: return null
        val stblChildren = parseChildBoxes(moov, stbl.payloadStart, stbl.end)

        // Sub-sample information boxes indicate non-XML binary attachments inside the sample.
        if (stblChildren.any { it.type == "subs" }) return null

        val stsd = stblChildren.firstOrNull { it.type == "stsd" } ?: return null
        val stsdEntries = parseStsdEntries(moov, stsd) ?: return null

        val stsc = stblChildren.firstOrNull { it.type == "stsc" } ?: return null
        val sampleDescriptionIndex = parseSingleChunkSampleDescriptionIndex(moov, stsc) ?: return null
        if (sampleDescriptionIndex > stsdEntries.size.toLong()) return null

        val selectedEntry = stsdEntries[(sampleDescriptionIndex - 1L).toInt()]
        if (selectedEntry.type != "stpp") return null

        val stsz = stblChildren.firstOrNull { it.type == "stsz" } ?: return null
        val sampleSize = parseSingleSampleSize(moov, stsz) ?: return null

        val sampleOffset = parseSingleChunkOffset(moov, stblChildren) ?: return null
        val tkhd = trakChildren.firstOrNull { it.type == "tkhd" }
        val enabled = isTrackEnabled(moov, tkhd)
        val hasTtmlNamespace = extractStppNamespace(moov, selectedEntry)
            .contains("ttml", ignoreCase = true)

        return StppTrackCandidate(
            order = order,
            enabled = enabled,
            hasTtmlNamespace = hasTtmlNamespace,
            sampleOffset = sampleOffset,
            sampleSize = sampleSize
        )
    }

    private fun parseStsdEntries(moov: ByteArray, stsd: MemoryBox): List<MemoryBox>? {
        if (stsd.payloadSize < 8) return null
        val entryCount = readUInt32Be(moov, stsd.payloadStart + 4)
        if (entryCount < 1L) return null
        val maxPossibleEntries = (stsd.payloadSize - 8) / 8L
        if (entryCount > maxPossibleEntries) return null

        val entries = ArrayList<MemoryBox>(entryCount.toInt())
        var pos = stsd.payloadStart + 8
        val end = stsd.end
        while (entries.size.toLong() < entryCount) {
            if (pos + 8 > end) return null
            val rawSize = readUInt32Be(moov, pos)
            val type = readFourCc(moov, pos + 4)
            var headerSize = 8
            val boxSize = when (rawSize) {
                1L -> {
                    if (pos + 16 > end) return null
                    headerSize = 16
                    readUInt64Be(moov, pos + 8).takeIf { it >= 16L } ?: return null
                }
                0L -> (end - pos).toLong()
                else -> rawSize
            }
            if (boxSize < headerSize || boxSize > (end - pos).toLong()) return null
            val boxEnd = pos + boxSize.toInt()
            entries.add(MemoryBox(type = type, payloadStart = pos + headerSize, end = boxEnd))
            pos = boxEnd
        }
        return entries.takeIf { pos == end }
    }

    private fun parseSingleChunkSampleDescriptionIndex(moov: ByteArray, stsc: MemoryBox): Long? {
        if (stsc.payloadSize != 20) return null
        val entryCount = readUInt32Be(moov, stsc.payloadStart + 4)
        if (entryCount != 1L) return null

        val firstChunk = readUInt32Be(moov, stsc.payloadStart + 8)
        val samplesPerChunk = readUInt32Be(moov, stsc.payloadStart + 12)
        val sampleDescriptionIndex = readUInt32Be(moov, stsc.payloadStart + 16)
        if (firstChunk != 1L || samplesPerChunk != 1L || sampleDescriptionIndex < 1L) {
            return null
        }
        return sampleDescriptionIndex
    }

    private fun parseSingleSampleSize(moov: ByteArray, stsz: MemoryBox): Long? {
        if (stsz.payloadSize < 12) return null
        val uniformSize = readUInt32Be(moov, stsz.payloadStart + 4)
        val sampleCount = readUInt32Be(moov, stsz.payloadStart + 8)
        if (sampleCount != 1L) {
            logDebug("Skipping multi-sample STPP track (sampleCount=$sampleCount)")
            return null
        }
        val size = if (uniformSize > 0L) {
            if (stsz.payloadSize != 12) return null
            uniformSize
        } else {
            if (stsz.payloadSize != 16) return null
            readUInt32Be(moov, stsz.payloadStart + 12)
        }
        return size.takeIf { it in 1L..MAX_SAMPLE_BYTES }
    }

    private fun parseSingleChunkOffset(moov: ByteArray, stblChildren: List<MemoryBox>): Long? {
        val offsets = stblChildren.singleOrNull { it.type == "co64" || it.type == "stco" } ?: return null
        if (offsets.type == "co64") {
            if (offsets.payloadSize != 16) return null
            val entryCount = readUInt32Be(moov, offsets.payloadStart + 4)
            if (entryCount != 1L) return null
            return readUInt64Be(moov, offsets.payloadStart + 8).takeIf { it >= 0L }
        }
        if (offsets.payloadSize != 12) return null
        val entryCount = readUInt32Be(moov, offsets.payloadStart + 4)
        if (entryCount != 1L) return null
        return readUInt32Be(moov, offsets.payloadStart + 8)
    }

    private fun isTrackEnabled(moov: ByteArray, tkhd: MemoryBox?): Boolean {
        if (tkhd == null || tkhd.payloadSize < 4) return true
        val flags = ((moov[tkhd.payloadStart + 1].toInt() and 0xFF) shl 16) or
            ((moov[tkhd.payloadStart + 2].toInt() and 0xFF) shl 8) or
            (moov[tkhd.payloadStart + 3].toInt() and 0xFF)
        return (flags and 0x1) != 0
    }

    private fun extractStppNamespace(moov: ByteArray, stppEntry: MemoryBox): String {
        val start = stppEntry.payloadStart + 8 // 6 bytes reserved + 2 bytes data_reference_index
        if (start >= stppEntry.end) return ""
        var end = start
        while (end < stppEntry.end && moov[end] != 0.toByte()) {
            end++
        }
        if (end <= start) return ""
        return String(moov, start, end - start, StandardCharsets.UTF_8)
    }

    private fun parseChildBoxes(data: ByteArray, start: Int, end: Int): List<MemoryBox> {
        val boxes = ArrayList<MemoryBox>()
        var pos = start
        while (pos + 8 <= end) {
            val rawSize = readUInt32Be(data, pos)
            val type = readFourCc(data, pos + 4)
            var headerSize = 8
            val boxSize = when (rawSize) {
                1L -> {
                    if (pos + 16 > end) break
                    headerSize = 16
                    readUInt64Be(data, pos + 8).takeIf { it >= 16L } ?: break
                }
                0L -> (end - pos).toLong()
                else -> rawSize
            }
            if (boxSize < headerSize || boxSize > (end - pos).toLong()) break
            val boxEnd = pos + boxSize.toInt()
            boxes.add(MemoryBox(type = type, payloadStart = pos + headerSize, end = boxEnd))
            pos = boxEnd
        }
        return boxes
    }

    private fun readFully(channel: FileChannel, offset: Long, destination: ByteArray): Boolean {
        val buffer = ByteBuffer.wrap(destination)
        var position = offset
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer, position)
            if (read <= 0) return false
            position += read
        }
        return true
    }

    private fun readFourCc(bytes: ByteArray, offset: Int): String =
        String(bytes, offset, 4, StandardCharsets.ISO_8859_1)

    private fun readUInt32Be(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFFL) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
            (bytes[offset + 3].toLong() and 0xFFL)

    private fun readUInt64Be(bytes: ByteArray, offset: Int): Long {
        val high = readUInt32Be(bytes, offset)
        val low = readUInt32Be(bytes, offset + 4)
        if ((high and 0x80000000L) != 0L) return -1L
        return (high shl 32) or low
    }

    private fun decodeUtf8StrippingBom(bytes: ByteArray): String? {
        val hasBom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        val offset = if (hasBom) 3 else 0
        return runCatching {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset))
                .toString()
                .trim()
        }.getOrNull()
    }

    private fun logDebug(message: String) {
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {
            // Unit tests run against unmocked android.util.Log stubs.
        }
    }
}
