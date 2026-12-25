package com.ella.music.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import java.lang.reflect.Proxy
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
        var maxFramesPerWrite: Int = Int.MAX_VALUE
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
            if (closed || length <= 0 || maxFramesPerWrite <= 0) return 0
            val maxBytes = maxFramesPerWrite.toLong() * bytesPerFrame
            val cappedLength = minOf(length.toLong(), maxBytes).toInt()
            val writableBytes = (cappedLength / bytesPerFrame) * bytesPerFrame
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

    @Test
    fun speedSwitchBeforePartialWriteRetryDoesNotShiftPositionBackwards() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        val stream = streams.single()
        stream.maxFramesPerWrite = 480

        val input = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 960)
        assertFalse(sink.handleBuffer(input, 1_000_000L, 1))
        assertEquals(480L, stream.writtenFrames)

        stream.framesReadValue = 480L
        val before = sink.getCurrentPositionUs(false)
        assertEquals(1_010_000L, before)

        // Speed switch requested before Media3 retries the remainder of the partial buffer.
        sink.setPlaybackParameters(PlaybackParameters(2.0f))

        assertTrue(sink.handleBuffer(input, 1_000_000L, 1))
        assertEquals(960L, stream.writtenFrames)
        assertEquals(
            "Position must not jump backwards on retry after speed switch",
            before,
            sink.getCurrentPositionUs(false)
        )

        // Next buffer starts at 1_020_000L and activates 2.0x Sonic at frame 960.
        stream.maxFramesPerWrite = Int.MAX_VALUE
        val nextBuffer = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000)
        feedCompletely(sink, nextBuffer, 1_020_000L)
        sink.playToEndOfStream()

        stream.framesReadValue = 960L
        assertEquals(1_020_000L, sink.getCurrentPositionUs(false))

        // 1.0s of media at 2.0x -> ~24_000 playout frames -> end at ~2_020_000 us.
        var prevPosUs = 1_020_000L
        var f = 1_960L
        while (f <= stream.writtenFrames) {
            stream.framesReadValue = f
            val posUs = sink.getCurrentPositionUs(f == stream.writtenFrames)
            assertTrue("Position jumped backward at f=$f: prev=$prevPosUs curr=$posUs", posUs >= prevPosUs)
            prevPosUs = posUs
            f += 1_000L
        }
        stream.framesReadValue = stream.writtenFrames
        val finalPosUs = sink.getCurrentPositionUs(true)
        assertTrue(
            "Final 2.0x media position ($finalPosUs us) should be near 2_020_000 us",
            abs(finalPosUs - 2_020_000L) < 25_000L
        )

        sink.reset()
    }

    @Test
    fun zeroWriteStallDuringRetryAndParameterDrainPreservesDataAndMonotonicPosition() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        val stream = streams.single()
        stream.maxFramesPerWrite = 480

        val buf1 = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 960)
        assertFalse(sink.handleBuffer(buf1, 1_000_000L, 1))
        stream.framesReadValue = 480L
        val before = sink.getCurrentPositionUs(false)
        assertEquals(1_010_000L, before)

        // Request 2.0x, then stall Oboe completely with zero-frame writes during retry.
        sink.setPlaybackParameters(PlaybackParameters(2.0f))
        stream.maxFramesPerWrite = 0
        assertFalse(sink.handleBuffer(buf1, 1_000_000L, 1))
        assertFalse(sink.handleBuffer(buf1, 1_000_000L, 1))
        assertEquals(480L, stream.writtenFrames)
        assertEquals(before, sink.getCurrentPositionUs(false))

        // Unblock partial retry.
        stream.maxFramesPerWrite = 480
        assertTrue(sink.handleBuffer(buf1, 1_000_000L, 1))
        assertEquals(960L, stream.writtenFrames)
        assertEquals(before, sink.getCurrentPositionUs(false))

        // Feed 0.5s at 2.0x starting at 1_020_000L.
        stream.maxFramesPerWrite = Int.MAX_VALUE
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 24_000), 1_020_000L)
        val afterSeg2Frames = stream.writtenFrames

        // Request 0.5x and stall Oboe with zero-frame writes during parameter drain.
        sink.setPlaybackParameters(PlaybackParameters(0.5f))
        val buf3 = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 24_000)
        val buf3InitialRemaining = buf3.remaining()
        stream.maxFramesPerWrite = 0
        assertFalse(sink.handleBuffer(buf3, 1_520_000L, 1))
        assertEquals(
            "New buffer must not be consumed while old Sonic pipeline is stalled draining",
            buf3InitialRemaining,
            buf3.remaining()
        )
        assertFalse(sink.handleBuffer(buf3, 1_520_000L, 1))
        assertEquals(afterSeg2Frames, stream.writtenFrames)

        // Resume writes and verify drain + 0.5x playback complete cleanly without backward jumps.
        stream.maxFramesPerWrite = 600
        feedCompletely(sink, buf3, 1_520_000L)
        stream.maxFramesPerWrite = Int.MAX_VALUE
        sink.playToEndOfStream()

        var prevPosUs = before
        var f = 480L
        while (f <= stream.writtenFrames) {
            stream.framesReadValue = f
            val posUs = sink.getCurrentPositionUs(f == stream.writtenFrames)
            assertTrue("Position jumped backward at f=$f: prev=$prevPosUs curr=$posUs", posUs >= prevPosUs)
            prevPosUs = posUs
            f += 600L
        }
        stream.framesReadValue = stream.writtenFrames
        val endPosUs = sink.getCurrentPositionUs(true)
        assertTrue(
            "Final media position ($endPosUs us) should be near 2_020_000 us",
            abs(endPosUs - 2_020_000L) < 30_000L
        )
        sink.reset()
    }

    @Test
    fun pipelineConsumedInputWithPendingOutputDrainsBeforeApplyingNextSpeedSwitch() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.setPlaybackParameters(PlaybackParameters(1.5f))
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        val stream = streams.single()
        // Small write cap so pipeline.queueInput(buf1) consumes all bytes while drainPipeline() stalls on pendingOutput.
        stream.maxFramesPerWrite = 200
        val buf1 = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 4_800) // 100ms media
        val firstDone = sink.handleBuffer(buf1, 1_000_000L, 1)
        assertFalse("Partial drain of pipeline output must return false", firstDone)
        assertFalse("Input buffer should be fully consumed into Sonic", buf1.hasRemaining())
        assertTrue("Some frames should have been written to Oboe", stream.writtenFrames > 0L)

        stream.framesReadValue = stream.writtenFrames
        val posBeforeSpeedSwitch = sink.getCurrentPositionUs(false)

        // Speed switch requested while pendingOutput from buf1 still remains in Oboe queue.
        sink.setPlaybackParameters(PlaybackParameters(2.0f))

        // Retry with remaining() == 0 must continue draining pendingOutput and NOT trigger 2.0x switch yet.
        assertFalse(sink.handleBuffer(buf1, 1_000_000L, 1))
        stream.framesReadValue = stream.writtenFrames
        val posMidDrain = sink.getCurrentPositionUs(false)
        assertTrue("Position must not jump backward mid-drain", posMidDrain >= posBeforeSpeedSwitch)

        stream.maxFramesPerWrite = Int.MAX_VALUE
        assertTrue("Retry should drain remaining pendingOutput and return true", sink.handleBuffer(buf1, 1_000_000L, 1))
        stream.framesReadValue = stream.writtenFrames
        val posAfterDrain = sink.getCurrentPositionUs(false)
        assertTrue("Position must not jump backward after drain", posAfterDrain >= posMidDrain)

        // Next new buffer at 1_100_000L applies the pending 2.0x switch.
        val buf2 = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000) // 1.0s media
        feedCompletely(sink, buf2, 1_100_000L)
        sink.playToEndOfStream()

        var prevPosUs = posAfterDrain
        var f = stream.framesReadValue
        while (f <= stream.writtenFrames) {
            stream.framesReadValue = f
            val posUs = sink.getCurrentPositionUs(f == stream.writtenFrames)
            assertTrue("Position jumped backward at f=$f: prev=$prevPosUs curr=$posUs", posUs >= prevPosUs)
            prevPosUs = posUs
            f += 1_000L
        }
        stream.framesReadValue = stream.writtenFrames
        val finalPosUs = sink.getCurrentPositionUs(true)
        assertTrue(
            "Final media position ($finalPosUs us) should be near 2_100_000 us",
            abs(finalPosUs - 2_100_000L) < 35_000L
        )
        sink.reset()
    }

    @Test
    fun consecutiveSpeedSwitchesUnderPartialWritesRemainStrictlyMonotonic() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        val stream = streams.single()
        stream.maxFramesPerWrite = 300

        val speeds = listOf(1.0f, 2.0f, 0.5f, 1.5f)
        val framesPerSegment = 24_000 // 0.5s media each -> total 2.0s media
        val chunkFrames = 1_200
        var mediaTimeUs = 0L
        var lastPosUs = 0L

        for (speed in speeds) {
            sink.setPlaybackParameters(PlaybackParameters(speed))
            var remainingFrames = framesPerSegment
            while (remainingFrames > 0) {
                val n = minOf(chunkFrames, remainingFrames)
                val buf = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, n)
                var guard = 0
                while (true) {
                    assertTrue("Stalled feeding buffer", guard++ < 200)
                    val done = sink.handleBuffer(buf, mediaTimeUs, 1)
                    stream.framesReadValue = stream.writtenFrames
                    val posUs = sink.getCurrentPositionUs(false)
                    assertTrue(
                        "Position jumped backward at speed=$speed mediaTimeUs=$mediaTimeUs: prev=$lastPosUs curr=$posUs",
                        posUs >= lastPosUs
                    )
                    lastPosUs = posUs
                    if (done) break
                }
                mediaTimeUs += Util.sampleCountToDurationUs(n.toLong(), sampleRate)
                remainingFrames -= n
            }
        }

        stream.maxFramesPerWrite = Int.MAX_VALUE
        sink.playToEndOfStream()
        stream.framesReadValue = stream.writtenFrames
        val finalPosUs = sink.getCurrentPositionUs(true)
        assertTrue("Final position must remain >= lastPosUs ($lastPosUs)", finalPosUs >= lastPosUs)
        assertTrue(
            "Final media position ($finalPosUs us) should be near 2_000_000 us",
            abs(finalPosUs - 2_000_000L) < 40_000L
        )
        sink.reset()
    }

    @Test
    fun flushMidPartialWriteAndMidParameterDrainClearsStateForPostSeekPlayback() {
        val sampleRate = 48_000
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        // Part A: partial write + pending speed change interrupted by flush().
        streams.last().maxFramesPerWrite = 480
        val preSeekBuf = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 960)
        assertFalse(sink.handleBuffer(preSeekBuf, 1_000_000L, 1))
        sink.setPlaybackParameters(PlaybackParameters(2.0f))

        sink.flush()
        assertEquals(2, streams.size)
        assertTrue(streams[0].closed)
        assertEquals(AudioSink.CURRENT_POSITION_NOT_SET, sink.getCurrentPositionUs(false))

        val postSeekStreamA = streams.last()
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000), 30_000_000L)
        sink.playToEndOfStream()
        assertTrue(sink.isSonicActiveForTest)
        assertEquals(30_000_000L, sink.getCurrentPositionUs(false))
        assertTrue(
            "Post-seek 2.0x output frames (${postSeekStreamA.writtenFrames}) should be near 24_000",
            abs(postSeekStreamA.writtenFrames - 24_000L) < 1_500L
        )
        postSeekStreamA.framesReadValue = postSeekStreamA.writtenFrames
        assertTrue(abs(sink.getCurrentPositionUs(true) - 31_000_000L) < 25_000L)

        // Part B: flush() interrupting mid-parameter-drain (1.5x -> 2.0x stalled while draining Sonic).
        sink.flush()
        sink.setPlaybackParameters(PlaybackParameters(1.5f))
        sink.flush()
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 4_800), 0L)

        sink.setPlaybackParameters(PlaybackParameters(2.0f))
        streams.last().maxFramesPerWrite = 100
        val stalledNewBuf = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 960)
        assertFalse(sink.handleBuffer(stalledNewBuf, 100_000L, 1))

        sink.flush()
        val postSeekStreamB = streams.last()
        feedCompletely(sink, generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, 48_000), 50_000_000L)
        sink.playToEndOfStream()
        assertTrue(sink.isSonicActiveForTest)
        assertTrue(
            "Post-seek 2.0x output frames (${postSeekStreamB.writtenFrames}) should be near 24_000 with no pre-seek leftovers",
            abs(postSeekStreamB.writtenFrames - 24_000L) < 1_500L
        )
        postSeekStreamB.framesReadValue = postSeekStreamB.writtenFrames
        assertTrue(abs(sink.getCurrentPositionUs(true) - 51_000_000L) < 25_000L)

        sink.reset()
    }

    @Test
    fun bufferedAaudioSpeedSwitchWindowTracksActivePlayoutSpeedAndExposesClockDrift() {
        val sampleRate = 48_000
        val targetBufferFrames = 5_760L // 120 ms AAudio ring buffer ahead of framesRead()
        val inputChunkFrames = 480 // 10 ms media per input buffer
        val streams = mutableListOf<FakeOboeStreamHandle>()
        val sink = createSink(openedStreams = streams)
        sink.configure(pcmFormat(sampleRate, 2, C.ENCODING_PCM_16BIT), 0, null)
        sink.play()

        val stream = streams.single()
        var nextMediaTimeUs = 0L
        fun topUpBuffer() {
            while (stream.writtenFrames - stream.framesReadValue < targetBufferFrames) {
                val buf = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, inputChunkFrames)
                feedCompletely(sink, buf, nextMediaTimeUs)
                nextMediaTimeUs += Util.sampleCountToDurationUs(inputChunkFrames.toLong(), sampleRate)
            }
        }

        // Pre-fill 120 ms at 1.0x before wall clock t = 0.
        topUpBuffer()
        assertEquals(1.0f, sink.playbackParameters.speed, 0.0f)
        assertEquals(1.0f, sink.activePlayoutSpeed(), 0.0f)

        var nowMs = 0L
        val probe = AudioClockProbe()
        val clockSink = ClockAudioSink(sink, probe, clockMs = { nowMs })
        // Simulate ExoPlayer's playback thread polling ClockAudioSink.getCurrentPositionUs() on each audio tick.
        fun pollAudioThreadSink(): Long = clockSink.getCurrentPositionUs(false)
        pollAudioThreadSink()

        val displayClock = PlaybackClock()
        val mediaItem = MediaItem.Builder().setMediaId("track-1").build()
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> {
                    val posUs = sink.getCurrentPositionUs(false)
                    if (posUs != AudioSink.CURRENT_POSITION_NOT_SET && posUs != C.TIME_UNSET) {
                        posUs / 1_000L
                    } else {
                        0L
                    }
                }
                "getPlaybackParameters" -> sink.playbackParameters
                "isPlaying" -> true
                "getPlayWhenReady" -> true
                "getPlaybackState" -> Player.STATE_READY
                "getDuration" -> 300_000L
                "getCurrentMediaItem" -> mediaItem
                "addListener", "removeListener" -> null
                else -> null
            }
        } as Player

        var lastPublishedSnapshot: PlaybackClockSnapshot? = null
        val serviceClock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { probe },
            outputIdentity = { "oboe" },
            clockMs = { nowMs },
            onPublish = { snap ->
                lastPublishedSnapshot = snap
                displayClock.update(snap)
            },
            checkLooper = false
        )

        try {
            // Prime start gate with a few 1.0x ticks before switching speed.
            var lastPublishMs = 0L
            var prevSinkPosUs = sink.getCurrentPositionUs(false)
            var prevDisplayMs = displayClock.position(nowMs) ?: 0L
            var sinkRegressions = 0
            var clockRegressions = 0

            val switchSchedule = linkedMapOf(
                496L to 2.0f,
                1_488L to 0.5f,
                2_480L to 1.92f,
                3_472L to 1.0f
            )

            data class TransitionStats(
                val label: String,
                val switchAtMs: Long,
                var lagMsToActiveMatch: Long = -1L,
                var maxOvershootMs: Long = Long.MIN_VALUE,
                var maxLagMs: Long = Long.MIN_VALUE,
                var maxClockPullbackMs: Long = 0L
            )

            val statsList = mutableListOf<TransitionStats>()
            var currentStats: TransitionStats? = null

            for (step in 1..280) { // 280 * 16 ms = 4,480 ms
                nowMs = step * 16L
                stream.framesReadValue += 16L * (sampleRate / 1_000L) // 768 output frames / 16 ms
                topUpBuffer()
                val sinkPosUs = pollAudioThreadSink()

                val newSpeed = switchSchedule[nowMs]
                if (newSpeed != null) {
                    val prevSpeed = sink.playbackParameters.speed
                    sink.setPlaybackParameters(PlaybackParameters(newSpeed))
                    // Feed one buffer so applyPendingPlaybackParameters records the checkpoint at framesSubmitted.
                    val buf = generateSineBuffer(sampleRate, 2, C.ENCODING_PCM_16BIT, inputChunkFrames)
                    feedCompletely(sink, buf, nextMediaTimeUs)
                    nextMediaTimeUs += Util.sampleCountToDurationUs(inputChunkFrames.toLong(), sampleRate)

                    assertEquals(newSpeed, sink.playbackParameters.speed, 0.0f)
                    // Because ~120 ms of prior PCM is still queued ahead of framesRead(), activePlayoutSpeed
                    // remains at the old speed right after the switch request.
                    assertEquals(
                        "Active playout speed should still be $prevSpeed immediately on switch to $newSpeed",
                        prevSpeed,
                        sink.activePlayoutSpeed(),
                        0.01f
                    )

                    currentStats = TransitionStats("${prevSpeed}x->${newSpeed}x", nowMs)
                    statsList += currentStats

                    serviceClock.publish()
                    lastPublishMs = nowMs
                } else if (nowMs - lastPublishMs >= 50L) {
                    serviceClock.publish()
                    lastPublishMs = nowMs
                }

                if (sinkPosUs < prevSinkPosUs) sinkRegressions++
                prevSinkPosUs = sinkPosUs

                val displayMs = displayClock.position(nowMs)!!
                val pullback = prevDisplayMs - displayMs
                if (pullback > 0L) {
                    clockRegressions++
                    currentStats?.let {
                        if (pullback > it.maxClockPullbackMs) it.maxClockPullbackMs = pullback
                    }
                }
                prevDisplayMs = displayMs

                val sinkMs = sinkPosUs / 1_000L
                val activeSpeed = sink.activePlayoutSpeed()
                val reqSpeed = sink.playbackParameters.speed
                currentStats?.let { st ->
                    if (st.lagMsToActiveMatch < 0L && abs(activeSpeed - reqSpeed) < 0.01f) {
                        st.lagMsToActiveMatch = nowMs - st.switchAtMs
                    }
                    val diff = displayMs - sinkMs
                    if (diff > st.maxOvershootMs) st.maxOvershootMs = diff
                    if (-diff > st.maxLagMs) st.maxLagMs = -diff
                }
            }

            assertTrue("Expected ServicePlaybackClock extrapolation to be active", lastPublishedSnapshot?.canExtrapolate == true)
            assertEquals("OboeAudioSink.getCurrentPositionUs() must never regress", 0, sinkRegressions)
            assertEquals("PlaybackClock must not pull back while continuously playing", 0, clockRegressions)

            assertEquals(4, statsList.size)
            for (st in statsList) {
                assertTrue(
                    "Expected ~120ms activePlayoutSpeed lag for ${st.label}, got ${st.lagMsToActiveMatch}ms",
                    st.lagMsToActiveMatch in 80L..200L
                )
                assertTrue(
                    "Expected lag <= 5ms for ${st.label}, got ${st.maxLagMs}ms",
                    st.maxLagMs <= 5L
                )
                assertTrue(
                    "Expected overshoot <= 75ms (bounded by 50ms publish cadence) for ${st.label}, got ${st.maxOvershootMs}ms",
                    st.maxOvershootMs <= 75L
                )
            }
            assertTrue(
                "Expected 1.0x->2.0x overshoot <= 20ms, got ${statsList[0].maxOvershootMs}ms",
                statsList[0].maxOvershootMs <= 20L
            )
            assertTrue(
                "Expected 0.5x->1.92x overshoot <= 35ms, got ${statsList[2].maxOvershootMs}ms",
                statsList[2].maxOvershootMs <= 35L
            )
        } finally {
            serviceClock.release()
            sink.reset()
        }
    }

    @Test
    fun probeWithoutOboeOrWithInvalidPlayoutSpeedFallsBackToPlayerPlaybackSpeed() {
        val probe = AudioClockProbe()
        var nowMs = 1_000L
        var sinkPosUs = 500_000L
        val nonOboeSink = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader,
            arrayOf(AudioSink::class.java)
        ) { _, method, _ ->
            if (method.name == "getCurrentPositionUs") sinkPosUs else null
        } as AudioSink

        val clockSink = ClockAudioSink(nonOboeSink, probe, clockMs = { nowMs })
        assertEquals(500_000L, clockSink.getCurrentPositionUs(false))
        assertEquals(null, probe.sample.activePlayoutSpeed)

        probe.record(nowMs, Float.NaN)
        assertEquals(null, probe.sample.activePlayoutSpeed)
        probe.record(nowMs, 0f)
        assertEquals(null, probe.sample.activePlayoutSpeed)
        probe.record(nowMs, -1.5f)
        assertEquals(null, probe.sample.activePlayoutSpeed)

        var requestedSpeed = 1.75f
        val mediaItem = MediaItem.Builder().setMediaId("track-fallback").build()
        val player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java)
        ) { _, method, _ ->
            when (method.name) {
                "getCurrentPosition" -> sinkPosUs / 1_000L
                "getPlaybackParameters" -> PlaybackParameters(requestedSpeed)
                "isPlaying" -> true
                "getPlayWhenReady" -> true
                "getPlaybackState" -> Player.STATE_READY
                "getDuration" -> 300_000L
                "getCurrentMediaItem" -> mediaItem
                "addListener", "removeListener" -> null
                else -> null
            }
        } as Player

        var lastSnap: PlaybackClockSnapshot? = null
        val serviceClock = ServicePlaybackClock(
            sessionPlayer = player,
            probe = { probe },
            outputIdentity = { "audiotrack" },
            clockMs = { nowMs },
            onPublish = { lastSnap = it },
            checkLooper = false
        )
        try {
            nowMs += 30L
            sinkPosUs += 52_500L
            clockSink.getCurrentPositionUs(false)
            serviceClock.publish()
            assertEquals(1.75f, lastSnap?.speed ?: 0f, 0.0f)

            requestedSpeed = 0.8f
            nowMs += 30L
            sinkPosUs += 24_000L
            probe.record(nowMs, Float.POSITIVE_INFINITY)
            serviceClock.publish()
            assertEquals(0.8f, lastSnap?.speed ?: 0f, 0.0f)
        } finally {
            serviceClock.release()
        }
    }
}
