package com.ella.music.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

@UnstableApi
class OboeAudioSinkSpeedTest {

    private class FakeOboeStreamHandle(
        val sampleRate: Int,
        val channelCount: Int,
        val encodingId: Int,
        override val isExclusive: Boolean
    ) : OboeStreamHandle {
        private val written = ByteArrayOutputStream()
        var framesReadValue: Long = 0L
        var started: Boolean = true
        var closed: Boolean = false
        var flushedCount: Int = 0

        val bytesPerFrame: Int = channelCount * when (encodingId) {
            0 -> 2
            1 -> 3
            2, 3 -> 4
            else -> 2
        }

        val writtenFrames: Long
            get() = written.size().toLong() / bytesPerFrame

        fun writtenBytes(): ByteArray = written.toByteArray()

        override fun write(buffer: ByteBuffer, offset: Int, length: Int, timeoutNanos: Long): Int {
            if (closed || length <= 0) return 0
            val writableBytes = (length / bytesPerFrame) * bytesPerFrame
            if (writableBytes <= 0) return 0
            val copy = ByteArray(writableBytes)
            val dup = buffer.duplicate()
            dup.position(offset)
            dup.get(copy, 0, writableBytes)
            written.write(copy)
            return writableBytes
        }

        override fun framesRead(): Long = framesReadValue

        override fun outputSampleRate(): Int = sampleRate

        override fun start() {
            started = true
        }

        override fun pause() {
            started = false
        }

        override fun flush() {
            flushedCount++
        }

        override fun close() {
            closed = true
        }
    }

    private fun createSink(
        exclusive: Boolean = false,
        processors: List<AudioProcessor> = emptyList(),
        openedStreams: MutableList<FakeOboeStreamHandle> = mutableListOf()
    ): OboeAudioSink = OboeAudioSink(
        audioApi = 1,
        exclusive = exclusive,
        processors = processors,
        deviceId = if (exclusive) 7 else 0,
        appContext = null,
        streamOpener = { rate, ch, encId, isExcl, _ ->
            FakeOboeStreamHandle(rate, ch, encId, isExcl).also { openedStreams += it }
        }
    )

    private fun pcmFormat(
        sampleRate: Int = 48_000,
        channelCount: Int = 2,
        encoding: @C.PcmEncoding Int = C.ENCODING_PCM_16BIT
    ): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_RAW)
        .setSampleRate(sampleRate)
        .setChannelCount(channelCount)
        .setPcmEncoding(encoding)
        .build()

    private fun generateSineBuffer(
        sampleRate: Int,
        channelCount: Int,
        encoding: @C.PcmEncoding Int,
        frameCount: Int,
        frequencyHz: Double = 440.0
    ): ByteBuffer {
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> error("Unsupported encoding: $encoding")
        }
        val buffer = ByteBuffer.allocateDirect(frameCount * channelCount * bytesPerSample)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (frame in 0 until frameCount) {
            val sample = (0.5 * sin(2.0 * PI * frequencyHz * frame / sampleRate)).toFloat()
            for (ch in 0 until channelCount) {
                when (encoding) {
                    C.ENCODING_PCM_16BIT -> buffer.putShort((sample * 32767f).roundToInt().toShort())
                    C.ENCODING_PCM_24BIT -> {
                        val v = (sample * 8388607f).roundToInt().coerceIn(-8388608, 8388607)
                        buffer.put((v and 0xFF).toByte())
                        buffer.put(((v shr 8) and 0xFF).toByte())
                        buffer.put(((v shr 16) and 0xFF).toByte())
                    }
                    C.ENCODING_PCM_32BIT -> {
                        val v = (sample.toDouble() * 2147483647.0).roundToLong()
                            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                            .toInt()
                        buffer.putInt(v)
                    }
                    C.ENCODING_PCM_FLOAT -> buffer.putFloat(sample)
                }
            }
        }
        buffer.flip()
        return buffer
    }

    private fun generatePatternBuffer(
        channelCount: Int,
        encoding: @C.PcmEncoding Int,
        frameCount: Int
    ): Pair<ByteBuffer, ByteArray> {
        val bytesPerSample = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> error("Unsupported encoding: $encoding")
        }
        val bytes = ByteArray(frameCount * channelCount * bytesPerSample)
        if (encoding == C.ENCODING_PCM_FLOAT) {
            val floatView = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frameCount * channelCount) {
                floatView.putFloat(((i % 100) - 50) / 100f)
            }
        } else {
            for (i in bytes.indices) {
                bytes[i] = ((i * 31 + 7) and 0xFF).toByte()
            }
        }
        val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.LITTLE_ENDIAN)
        direct.put(bytes)
        direct.flip()
        return direct to bytes
    }

    private fun feedCompletely(
        sink: OboeAudioSink,
        buffer: ByteBuffer,
        presentationTimeUs: Long
    ) {
        var guard = 0
        while (buffer.hasRemaining()) {
            assertTrue("handleBuffer stalled", guard++ < 100)
            sink.handleBuffer(buffer, presentationTimeUs, 1)
        }
    }

    @Test
    fun unityPlaybackBypassesSonicAndPassesBytesBitExactForAllPcmEncodings() {
        val encodings = listOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT
        )
        for (encoding in encodings) {
            val streams = mutableListOf<FakeOboeStreamHandle>()
            val sink = createSink(openedStreams = streams)
            sink.configure(pcmFormat(48_000, 2, encoding), 0, null)
            sink.play()

            assertFalse("Sonic must stay inactive at 1.0x for encoding=$encoding", sink.isSonicActiveForTest)

            val (inputBuffer, expectedBytes) = generatePatternBuffer(2, encoding, 2_048)
            feedCompletely(sink, inputBuffer, 0L)
            sink.playToEndOfStream()

            assertEquals(1, streams.size)
            assertArrayEquals(
                "1.0x output bytes must match input bit-for-bit for encoding=$encoding",
                expectedBytes,
                streams.single().writtenBytes()
            )
            sink.reset()
        }
    }

    @Test
    fun speedScalingProducesExpectedFrameRatioAndMediaPositionRateAcrossAllEncodings() {
        val sampleRate = 48_000
        val inputFrames = 48_000 // 1.0s of media
        val speeds = listOf(0.5f, 1.5f, 2.0f)
        val encodings = listOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT
        )

        for (encoding in encodings) {
            for (speed in speeds) {
                val streams = mutableListOf<FakeOboeStreamHandle>()
                val sink = createSink(openedStreams = streams)
                sink.setPlaybackParameters(PlaybackParameters(speed, 1.0f))
                sink.configure(pcmFormat(sampleRate, 2, encoding), 0, null)
                sink.play()

                assertTrue("Sonic must be active at speed=$speed encoding=$encoding", sink.isSonicActiveForTest)

                val input = generateSineBuffer(sampleRate, 2, encoding, inputFrames)
                feedCompletely(sink, input, 0L)
                sink.playToEndOfStream()

                val stream = streams.single()
                val expectedFrames = inputFrames / speed.toDouble()
                val actualFrames = stream.writtenFrames.toDouble()
                assertTrue(
                    "Output frames ($actualFrames) should be within 3% of expected ($expectedFrames) at speed=$speed encoding=$encoding",
                    abs(actualFrames - expectedFrames) / expectedFrames < 0.03
                )

                // Midpoint check: half of the playout frames should advance media time by ~0.5s.
                stream.framesReadValue = stream.writtenFrames / 2
                val midPosUs = sink.getCurrentPositionUs(false)
                assertTrue(
                    "Midpoint media time ($midPosUs us) should be near 500_000 us at speed=$speed encoding=$encoding",
                    abs(midPosUs - 500_000L) < 25_000L
                )

                // End-of-stream check: full playout frames should advance media time to ~1.0s.
                stream.framesReadValue = stream.writtenFrames
                val endPosUs = sink.getCurrentPositionUs(true)
                assertTrue(
                    "End media time ($endPosUs us) should be near 1_000_000 us at speed=$speed encoding=$encoding",
                    abs(endPosUs - 1_000_000L) < 25_000L
                )
                assertTrue("Sink must report ended once Oboe reads all submitted frames", sink.isEnded)

                sink.reset()
            }
        }
    }

    @Test
    fun pitchShiftActivatesSonicPreservesDurationAndTracksMediaRate() {
        val sampleRate = 48_000
        val inputFrames = 48_000
        val encodings = listOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)

        for (encoding in encodings) {
            val streams = mutableListOf<FakeOboeStreamHandle>()
            val sink = createSink(openedStreams = streams)
            sink.setPlaybackParameters(PlaybackParameters(1.0f, 1.25f))
            sink.configure(pcmFormat(sampleRate, 2, encoding), 0, null)
            sink.play()

            assertTrue("Sonic must be active for pitch != 1.0f", sink.isSonicActiveForTest)

            val input = generateSineBuffer(sampleRate, 2, encoding, inputFrames)
            feedCompletely(sink, input, 0L)
            sink.playToEndOfStream()

            val stream = streams.single()
            assertTrue(
                "Pitch-only shift should preserve duration (~48000 frames), got ${stream.writtenFrames}",
                abs(stream.writtenFrames - inputFrames) < 1_500
            )
            stream.framesReadValue = stream.writtenFrames
            val endPosUs = sink.getCurrentPositionUs(true)
            assertTrue(
                "Pitch-only shift end media time ($endPosUs us) should be near 1_000_000 us",
                abs(endPosUs - 1_000_000L) < 25_000L
            )
            sink.reset()
        }
    }

    @Test
    fun midPlaybackSpeedSwitchingIsMonotonicContinuousWithoutReopeningOboeStream() {
        val sampleRate = 48_000
        val framesPerSegment = 48_000 // 1.0s of media per segment
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_24BIT), 0, null)
        sink.play()

        // Segment 1: 1.0x for [0s, 1s) -> 48_000 output frames
        assertFalse(sink.isSonicActiveForTest)
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_24BIT, framesPerSegment), 0L)
        val seg1EndFrames = streams.single().writtenFrames
        assertEquals(48_000L, seg1EndFrames)

        // Switch 1.0x -> 2.0x mid-playback without reopening Oboe stream.
        sink.setPlaybackParameters(PlaybackParameters(2.0f))
        assertEquals(PlaybackParameters(2.0f), sink.playbackParameters)
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_24BIT, framesPerSegment), 1_000_000L)
        assertTrue(sink.isSonicActiveForTest)
        assertEquals("Oboe stream must not be reopened when switching 1x -> 2x", 1, streams.size)

        // Switch 2.0x -> 0.5x mid-playback without reopening Oboe stream.
        sink.setPlaybackParameters(PlaybackParameters(0.5f))
        assertEquals(PlaybackParameters(0.5f), sink.playbackParameters)
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_24BIT, framesPerSegment), 2_000_000L)
        sink.playToEndOfStream()
        assertEquals("Oboe stream must not be reopened when switching 2x -> 0.5x", 1, streams.size)

        val stream = streams.single()
        val totalFrames = stream.writtenFrames
        assertTrue("Total output frames ($totalFrames) should reflect 1s@1x + 1s@2x + 1s@0.5x (~168000)", abs(totalFrames - 168_000L) < 5_000L)

        // Verify segment-level media rates BEFORE advancing framesRead past earlier checkpoints:
        // In segment 1 (0..48k): 24k framesRead -> 500_000 us (1.0x)
        stream.framesReadValue = 24_000L
        assertEquals(500_000L, sink.getCurrentPositionUs(false))

        // At segment 1->2 boundary (48k framesRead): 1_000_000 us
        stream.framesReadValue = 48_000L
        assertEquals(1_000_000L, sink.getCurrentPositionUs(false))

        // Midpoint of segment 2 (48k + 12k = 60k framesRead, 250ms playout at 2.0x): ~1_500_000 us
        stream.framesReadValue = 60_000L
        val seg2MidUs = sink.getCurrentPositionUs(false)
        assertTrue("2.0x segment midpoint should be ~1_500_000 us, was $seg2MidUs", abs(seg2MidUs - 1_500_000L) < 25_000L)

        // Continue walking framesRead forward across segment 2->3 and all the way to totalFrames,
        // verifying strict monotonicity without backward jumps or large forward spikes.
        var previousPosUs = seg2MidUs
        val stepFrames = 1_200L // 25ms playout step
        var frames = 61_200L
        while (frames <= totalFrames) {
            stream.framesReadValue = frames
            val posUs = sink.getCurrentPositionUs(frames == totalFrames)
            assertTrue("Position must be non-negative: $posUs", posUs >= 0L)
            assertTrue(
                "Position jumped backward at frames=$frames: prev=$previousPosUs, curr=$posUs",
                posUs >= previousPosUs
            )
            val deltaUs = posUs - previousPosUs
            // Maximum plausible media step in 25ms playout at 2.0x is 50ms (+ small Sonic rounding margin).
            assertTrue(
                "Position spiked forward too sharply at frames=$frames: delta=$deltaUs us",
                deltaUs <= 75_000L
            )
            previousPosUs = posUs
            frames += stepFrames
        }

        // End of segment 3 (totalFrames): ~3_000_000 us
        stream.framesReadValue = totalFrames
        val finalPosUs = sink.getCurrentPositionUs(true)
        assertTrue("Final position should be ~3_000_000 us, was $finalPosUs", abs(finalPosUs - 3_000_000L) < 40_000L)

        sink.reset()
    }

    @Test
    fun flushAndEndOfStreamResetPositionAndSeekCleanly() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.setPlaybackParameters(PlaybackParameters(2.0f))
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000), 0L)
        streams.last().framesReadValue = 12_000L // 250ms playout = 500ms media
        assertTrue(abs(sink.getCurrentPositionUs(false) - 500_000L) < 25_000L)

        // Seek via flush(): position is unset until the first post-seek buffer arrives.
        sink.flush()
        assertEquals(2, streams.size)
        assertTrue(streams[0].closed)
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
        assertFalse(sink.isEnded)

        // Feed post-seek buffer at 30s presentationTimeUs while still at 2.0x.
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000), 30_000_000L)
        sink.playToEndOfStream()
        val seekStream = streams.last()
        assertEquals(0L, seekStream.framesReadValue)
        assertEquals(30_000_000L, sink.getCurrentPositionUs(false))
        assertFalse(sink.isEnded)

        seekStream.framesReadValue = seekStream.writtenFrames
        val afterSeekEndUs = sink.getCurrentPositionUs(true)
        assertTrue(
            "Post-seek end position ($afterSeekEndUs) should be near 31_000_000 us",
            abs(afterSeekEndUs - 31_000_000L) < 25_000L
        )
        assertTrue(sink.isEnded)

        sink.reset()
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))
    }

    @Test
    fun usbExclusiveModeSupportsSpeedChangesAcrossAllPcmEncodingsWithoutUnhandledFormatException() {
        val sampleRate = 96_000
        val inputFrames = 48_000 // 0.5s of 96kHz media
        val encodings = listOf(
            C.ENCODING_PCM_16BIT,
            C.ENCODING_PCM_24BIT,
            C.ENCODING_PCM_32BIT,
            C.ENCODING_PCM_FLOAT
        )

        for (encoding in encodings) {
            val streams = mutableListOf<FakeOboeStreamHandle>()
            val sink = createSink(exclusive = true, openedStreams = streams)
            sink.setPlaybackParameters(PlaybackParameters(2.0f))
            sink.configure(pcmFormat(sampleRate, 2, encoding), 0, null)
            sink.play()

            val stream = streams.single()
            assertTrue(stream.isExclusive)
            assertTrue(sink.isSonicActiveForTest)

            feedCompletely(sink, generateSineBuffer(sampleRate, 2, encoding, inputFrames), 0L)
            sink.playToEndOfStream()

            val expectedFrames = inputFrames / 2L
            assertTrue(
                "USB exclusive 2.0x output frames (${stream.writtenFrames}) should be near $expectedFrames for encoding=$encoding",
                abs(stream.writtenFrames - expectedFrames) < 1_500L
            )
            stream.framesReadValue = stream.writtenFrames
            val endPosUs = sink.getCurrentPositionUs(true)
            assertTrue(
                "USB exclusive 2.0x media position ($endPosUs us) should be near 500_000 us for encoding=$encoding",
                abs(endPosUs - 500_000L) < 20_000L
            )
            sink.reset()
        }
    }
}
