/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of raw_fft_convolver.cpp (uniform partitioned overlap-save convolver),
 * FftConvolverController.kt (resampling, limits) and FftConvolverIrLoader.kt (WAV reader).
 * See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Decoded impulse response: interleaved float samples at [sampleRate], mono or stereo.
 *
 * @param samples interleaved frames * channels floats, finite, each in [-8, 8]
 * @param frames number of IR frames
 * @param channels 1 or 2
 * @param sampleRate sample rate the IR was authored at, before any resampling
 * @param truncatedFromFrames source frame count before truncation to [MAX_SOURCE_FRAMES], or -1 if not truncated
 */
class ImpulseResponse(
    val samples: FloatArray,
    val frames: Int,
    val channels: Int,
    val sampleRate: Int,
    val truncatedFromFrames: Int = -1
)

/**
 * WAV impulse-response reader. Uses only `java.io`/`java.nio` so it stays testable off-device; the
 * caller hands it a stream or a path (e.g. from a content URI it resolved itself).
 *
 * Supported input, as in RawS: RIFF/WAVE PCM 8/16/24/32-bit integer and IEEE float 32-bit, mono or
 * stereo, any sample rate from 8 kHz to 768 kHz. Files above [MAX_FILE_BYTES] or with more than
 * [MAX_SOURCE_FRAMES] frames are rejected / truncated rather than failing silently:
 * [ImpulseResponse.truncatedFromFrames] reports a truncation.
 */
object ImpulseResponseWavLoader {
    const val MAX_FILE_BYTES = 32 * 1024 * 1024
    const val MAX_SOURCE_FRAMES = 262_144

    /** Reads the whole stream (bounded by [MAX_FILE_BYTES]); the stream is closed. */
    @Throws(IOException::class)
    fun load(stream: InputStream): ImpulseResponse {
        val bytes = readLimited(stream)
        return decodeWave(bytes)
    }

    @Throws(IOException::class)
    fun load(path: String): ImpulseResponse = load(File(path).inputStream())

    @Throws(IOException::class)
    fun load(file: File): ImpulseResponse = load(file.inputStream())

    private fun readLimited(stream: InputStream): ByteArray {
        stream.use { input ->
            var buffer = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                if (total == buffer.size) {
                    if (buffer.size >= MAX_FILE_BYTES) throw IOException("IR file is larger than 32 MB")
                    buffer = buffer.copyOf(minOf(MAX_FILE_BYTES, buffer.size * 2))
                }
                val read = input.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            return buffer.copyOf(total)
        }
    }

    private fun decodeWave(bytes: ByteArray): ImpulseResponse {
        if (bytes.size < 44) throw IOException("The selected file is not a valid WAV IR")
        if (ascii(bytes, 0, 4) != "RIFF" || ascii(bytes, 8, 4) != "WAVE") {
            throw IOException("Only RIFF/WAVE impulse responses are supported")
        }

        var formatTag = 0
        var channels = 0
        var sampleRate = 0
        var blockAlign = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        var cursor = 12
        while (cursor + 8 <= bytes.size) {
            val chunkId = ascii(bytes, cursor, 4)
            val declaredSize = littleInt(bytes, cursor + 4).toLong() and 0xFFFF_FFFFL
            val chunkData = cursor + 8
            if (chunkData > bytes.size) break
            val available = bytes.size - chunkData
            val safeSize = minOf(declaredSize, available.toLong()).toInt()

            when (chunkId) {
                "fmt " -> {
                    if (safeSize < 16) throw IOException("Invalid WAV format chunk")
                    formatTag = littleShort(bytes, chunkData)
                    channels = littleShort(bytes, chunkData + 2)
                    sampleRate = littleInt(bytes, chunkData + 4)
                    blockAlign = littleShort(bytes, chunkData + 12)
                    bitsPerSample = littleShort(bytes, chunkData + 14)
                    // WAVE_FORMAT_EXTENSIBLE keeps the real tag at the start of the SubFormat GUID.
                    if (formatTag == 0xFFFE && safeSize >= 40) formatTag = littleShort(bytes, chunkData + 24)
                }
                "data" -> {
                    dataOffset = chunkData
                    dataSize = safeSize
                }
            }
            val padded = declaredSize + (declaredSize and 1L)
            val next = chunkData.toLong() + padded
            if (next <= cursor || next > Int.MAX_VALUE) break
            cursor = next.toInt()
        }

        if (formatTag != 1 && formatTag != 3) throw IOException("Unsupported WAV encoding (format $formatTag)")
        if (channels !in 1..2) throw IOException("IR must be mono or stereo")
        if (sampleRate !in 8_000..768_000) throw IOException("Invalid IR sample rate")
        if (dataOffset < 0 || dataSize <= 0) throw IOException("WAV file does not contain audio data")

        val bytesPerSample = maxOf(1, (bitsPerSample + 7) / 8)
        val expectedBlockAlign = channels * bytesPerSample
        val safeBlockAlign = if (blockAlign >= expectedBlockAlign) blockAlign else expectedBlockAlign
        if (safeBlockAlign <= 0) throw IOException("Invalid WAV block alignment")

        val supported = when (formatTag) {
            1 -> bitsPerSample in setOf(8, 16, 24, 32)
            3 -> bitsPerSample == 32
            else -> false
        }
        if (!supported) throw IOException("Unsupported WAV bit depth: $bitsPerSample-bit")

        val availableFrames = dataSize / safeBlockAlign
        val truncatedFrom = if (availableFrames > MAX_SOURCE_FRAMES) availableFrames else -1
        val frames = minOf(availableFrames, MAX_SOURCE_FRAMES)
        if (frames <= 0) throw IOException("IR file contains no samples")

        val samples = FloatArray(frames * channels)
        var frameOffset = dataOffset
        for (frame in 0 until frames) {
            for (channel in 0 until channels) {
                val sampleOffset = frameOffset + channel * bytesPerSample
                val value = when {
                    formatTag == 3 -> Float.fromBits(littleInt(bytes, sampleOffset))
                    bitsPerSample == 8 -> ((bytes[sampleOffset].toInt() and 0xFF) - 128) / 128f
                    bitsPerSample == 16 -> littleShort(bytes, sampleOffset).toShort().toInt() / 32768f
                    bitsPerSample == 24 -> littleSigned24(bytes, sampleOffset) / 8_388_608f
                    else -> littleInt(bytes, sampleOffset) / 2_147_483_648f
                }
                samples[frame * channels + channel] = if (value.isFinite()) value.coerceIn(-8f, 8f) else 0f
            }
            frameOffset += safeBlockAlign
        }
        return ImpulseResponse(samples, frames, channels, sampleRate, truncatedFrom)
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > bytes.size) return ""
        return String(bytes, offset, length, Charsets.US_ASCII)
    }

    private fun littleShort(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 2 > bytes.size) throw IOException("Unexpected end of WAV file")
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun littleSigned24(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 3 > bytes.size) throw IOException("Unexpected end of WAV file")
        var value = (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16)
        if ((value and 0x0080_0000) != 0) value = value or -0x0100_0000
        return value
    }

    private fun littleInt(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) throw IOException("Unexpected end of WAV file")
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}

/**
 * Result of [FftConvolver.loadIr]: reports what the engine actually kept.
 *
 * @property accepted false if the IR was rejected (bad channel count, empty)
 * @property frames IR frames after truncation to [FftConvolver.MAX_IR_FRAMES]
 * @property truncatedFrames number of source frames dropped by that limit (0 if none)
 * @property partitionSize block size chosen for this IR
 * @property latencyFrames processing latency = [partitionSize] + pre-delay
 */
class ConvolverLoadResult(
    val accepted: Boolean,
    val frames: Int,
    val truncatedFrames: Int,
    val partitionSize: Int,
    val latencyFrames: Int
)

/**
 * Realtime uniform-partitioned FFT convolver (overlap-save), ported from RawS's RawFftConvolver.
 *
 * Design: the IR is split into partitions of B frames (B chosen from the IR length, 256..2048),
 * each partition's spectrum is precomputed with an FFT of size 2B. Every B input frames the engine
 * transforms the new block, multiplies it against every IR partition spectrum and accumulates the
 * products with the spectra of the previous input blocks (kept in a ring), then runs one inverse
 * FFT per output channel. Cost per output sample is proportional to the number of partitions, so a
 * multi-second IR stays practical: at 48 kHz a 2 s IR with B = 1024 is 94 partitions, i.e. two
 * 2048-point FFTs and 94 * 2048 complex multiplies per channel every 1024 frames.
 *
 * Latency is exactly one partition (B frames) plus any pre-delay, because the first output sample
 * of a block needs the whole block transformed. It is reported by [getLatencyFrames]; the caller
 * should compensate if it aligns the wet path with anything else.
 *
 * Mix/enable behaviour follows RawS: enabling crossfades to the wet path only after the first wet
 * block is available (no mute or click), disabling crossfades back over 24 ms. The convolved
 * branch has its own instant-attack safety limiter at 0.94 so hot IRs cannot clip later stages.
 *
 * IR routing: a mono IR is applied to both channels; a stereo IR is applied per channel
 * (L->L, R->R). Four-channel full-matrix IRs are not supported here (Halcyon's chain is stereo).
 *
 * @param sampleRate processing sample rate in Hz (at least 8000)
 * @param channels 1 or 2; other counts leave the audio untouched
 */
class FftConvolver(sampleRate: Int, channels: Int = 2) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private val streamChannels = channels.coerceIn(1, 2)

    // Kernel (set by loadIr)
    private var kernel: Kernel? = null

    // Processing state for the current kernel
    private var pendingInput = FloatArray(0)
    private var inputHistory = FloatArray(0) // [channel][partition][bin] as re/im interleaved
    private var overlap = FloatArray(0)
    private var wetBlock = FloatArray(0)
    private var fftBufferRe = FloatArray(0)
    private var fftBufferIm = FloatArray(0)
    private var outputQueue = FloatArray(0)
    private var wetDelay = FloatArray(0)
    private var pendingFrames = 0
    private var writePartition = 0
    private var outputRead = 0
    private var outputCount = 0
    private var wetDelayWriteFrame = 0
    private var maxPreDelayFrames = 1
    private var outputPrimed = false
    private var activationMix = 0f
    private var limiterGain = 1f
    private val limiterRelease = 1.0f - exp(-1.0 / (0.160 * rate)).toFloat()
    private val transitionStep = 1f / (0.024f * maxOf(rate, 8_000))

    private var requestedEnabled = false
    private var transitionActive = false
    private var wet = 1f
    private var dry = 0f
    private var gainLinear = 1f
    private var preDelayMs = 0f
    private var preDelayFrames = 0

    private class Kernel(
        val irFrames: Int,
        val irChannels: Int,
        val partitionSize: Int,
        val fftSize: Int,
        val partitionCount: Int,
        val pathCount: Int,
        val spectra: FloatArray,
        val table: FftTable
    )

    init {
        allocateState(null)
    }

    fun setEnabled(enabled: Boolean) {
        val previous = requestedEnabled
        requestedEnabled = enabled
        val current = kernel
        if (enabled && !previous && current != null) {
            // Clean history; the activation crossfade starts from the live input.
            resetState()
            transitionActive = true
        } else if (!enabled && previous && current != null) {
            transitionActive = true
        } else if (current == null) {
            transitionActive = false
        }
    }

    /** True while the wet path is wanted or a crossfade to/from it is still running. */
    fun isEnabled(): Boolean = requestedEnabled || transitionActive

    fun isRequestedEnabled(): Boolean = requestedEnabled

    /** True once an IR is loaded; `process()` is a no-op until then. */
    fun isReady(): Boolean = kernel != null

    fun setWetDry(wet: Float, dry: Float) {
        this.wet = wet.finiteOrConv(1f).coerceIn(0f, 2f)
        this.dry = dry.finiteOrConv(0f).coerceIn(0f, 2f)
    }

    fun setGainDb(gainDb: Float) {
        gainLinear = 10f.pow(gainDb.finiteOrConv(0f).coerceIn(-24f, 24f) / 20f)
    }

    fun setPreDelayMs(preDelayMs: Float) {
        this.preDelayMs = preDelayMs.finiteOrConv(0f).coerceIn(0f, 500f)
        preDelayFrames = (this.preDelayMs * maxOf(rate, 8_000) / 1_000f).roundToInt()
    }

    fun setMix(wet: Float, dry: Float, gainDb: Float, preDelayMs: Float) {
        setWetDry(wet, dry)
        setGainDb(gainDb)
        setPreDelayMs(preDelayMs)
    }

    /**
     * Load an impulse response. [ir] is interleaved, [frames] frames, [irChannels] 1 or 2, and must
     * already be at this convolver's sample rate (see [prepareIr]). IRs longer than
     * [MAX_IR_FRAMES] are truncated; the returned result reports this through
     * [ConvolverLoadResult.truncatedFrames].
     *
     * @return the load result; [ConvolverLoadResult.accepted] is false for an empty IR or an
     * unsupported channel count, in which case the previous kernel (if any) is kept.
     */
    fun loadIr(ir: FloatArray, frames: Int, irChannels: Int): ConvolverLoadResult {
        if (frames <= 0 || irChannels !in 1..2 || ir.size < frames * irChannels) {
            return ConvolverLoadResult(false, 0, 0, 0, getLatencyFrames())
        }
        val truncated = maxOf(0, frames - MAX_IR_FRAMES)
        val safeFrames = minOf(frames, MAX_IR_FRAMES)
        val pathCount = if (irChannels == 1) 1 else streamChannels
        val partitionSize = choosePartitionSize(safeFrames, pathCount)
        val fftSize = partitionSize * 2
        val partitionCount = (safeFrames + partitionSize - 1) / partitionSize

        val table = FftTable(fftSize)
        val spectra = FloatArray(pathCount * partitionCount * fftSize * 2)
        val re = FloatArray(fftSize)
        val im = FloatArray(fftSize)
        var offset = 0
        for (path in 0 until pathCount) {
            val sourceIrChannel = if (irChannels == 1) 0 else path
            for (partition in 0 until partitionCount) {
                re.fill(0f); im.fill(0f)
                val first = partition * partitionSize
                val count = minOf(partitionSize, safeFrames - first)
                for (frame in 0 until count) {
                    val value = ir[(first + frame) * irChannels + sourceIrChannel]
                    re[frame] = if (value.isFinite()) value.coerceIn(-8f, 8f) else 0f
                }
                table.fft(re, im, inverse = false)
                System.arraycopy(re, 0, spectra, offset, fftSize)
                System.arraycopy(im, 0, spectra, offset + fftSize, fftSize)
                offset += fftSize * 2
            }
        }

        val next = Kernel(safeFrames, irChannels, partitionSize, fftSize, partitionCount, pathCount, spectra, table)
        kernel = next
        allocateState(next)
        resetState()
        transitionActive = requestedEnabled
        return ConvolverLoadResult(true, safeFrames, truncated, partitionSize, getLatencyFrames())
    }

    fun clearIr() {
        kernel = null
        transitionActive = false
        resetState()
    }

    /** Processing latency in frames: one partition plus the pre-delay. 0 when no IR is loaded. */
    fun getLatencyFrames(): Int = (kernel?.partitionSize ?: 0) + preDelayFrames

    fun getPreDelayFrames(): Int = preDelayFrames

    fun getIrFrames(): Int = kernel?.irFrames ?: 0

    fun getIrChannels(): Int = kernel?.irChannels ?: 0

    fun getPartitionSize(): Int = kernel?.partitionSize ?: 0

    fun getStreamChannels(): Int = streamChannels

    /** Clear all history so convolution restarts from silence (call on seeks and track changes). */
    fun reset() = resetState()

    /**
     * Process interleaved float PCM in place. Does nothing when no IR is loaded or the effect is
     * fully bypassed. Allocates nothing.
     */
    fun process(buffer: FloatArray, frames: Int, channels: Int) {
        val k = kernel ?: run { transitionActive = false; return }
        if (!requestedEnabled && !transitionActive) return
        if (frames <= 0 || channels != streamChannels || buffer.size < frames * channels) {
            if (channels != streamChannels) transitionActive = false
            return
        }
        val block = k.partitionSize
        val sc = streamChannels
        val limiterCeiling = LIMITER_CEILING
        val wetGain = wet
        val dryGain = dry
        val gain = gainLinear
        val preDelay = preDelayFrames.coerceIn(0, maxPreDelayFrames - 1)

        for (frame in 0 until frames) {
            val hadWetOutput = outputPrimed && outputCount >= sc
            val base = frame * sc
            // Read input into the pending block and fetch this frame's wet/dry output.
            for (channel in 0 until sc) {
                val input = buffer[base + channel].finiteOrConv(0f)
                pendingInput[pendingFrames * sc + channel] = input
                frameInput[channel] = input
                frameProcessed[channel] = if (hadWetOutput) popOutput() else input
            }
            pendingFrames++
            if (pendingFrames >= block) {
                processBlock(wetGain, dryGain, gain, preDelay)
            }

            // Crossfade only once real wet output exists; before that the live input passes through.
            val targetEnabled = requestedEnabled
            if (targetEnabled && hadWetOutput) {
                activationMix = minOf(1f, activationMix + transitionStep)
            } else if (!targetEnabled) {
                activationMix = maxOf(0f, activationMix - transitionStep)
            }
            val mix = if (hadWetOutput) activationMix else 0f
            var peak = 0f
            for (channel in 0 until sc) peak = maxOf(peak, abs(frameProcessed[channel]))
            val limiterTarget = if (peak > limiterCeiling) limiterCeiling / (peak + 1e-12f) else 1f
            if (limiterTarget < limiterGain) {
                limiterGain = limiterTarget
            } else {
                limiterGain += (limiterTarget - limiterGain) * limiterRelease
            }
            for (channel in 0 until sc) {
                val limited = frameProcessed[channel] * limiterGain
                val blended = frameInput[channel] + (limited - frameInput[channel]) * mix
                buffer[base + channel] = if (blended.isFinite()) blended.coerceIn(-0.999f, 0.999f) else 0f
            }
        }

        val finished = if (requestedEnabled) activationMix >= 0.9999f else activationMix <= 0.0001f
        if (finished) transitionActive = false
    }

    private val frameInput = FloatArray(2)
    private val frameProcessed = FloatArray(2)

    private fun allocateState(k: Kernel?) {
        val block = k?.partitionSize ?: 0
        val partitions = k?.partitionCount ?: 0
        val fftSize = k?.fftSize ?: 0
        val sc = streamChannels
        pendingInput = FloatArray(block * sc)
        inputHistory = FloatArray(sc * partitions * fftSize * 2)
        overlap = FloatArray(sc * block)
        wetBlock = FloatArray(sc * block)
        fftBufferRe = FloatArray(fftSize)
        fftBufferIm = FloatArray(fftSize)
        outputQueue = FloatArray(block * sc * 2)
        maxPreDelayFrames = maxOf(1, rate / 2 + 1)
        wetDelay = FloatArray(maxPreDelayFrames * sc)
    }

    private fun resetState() {
        pendingInput.fill(0f)
        inputHistory.fill(0f)
        overlap.fill(0f)
        wetBlock.fill(0f)
        outputQueue.fill(0f)
        wetDelay.fill(0f)
        pendingFrames = 0
        writePartition = 0
        outputRead = 0
        outputCount = 0
        wetDelayWriteFrame = 0
        outputPrimed = false
        activationMix = 0f
        limiterGain = 1f
    }

    private fun pushOutput(value: Float) {
        if (outputCount >= outputQueue.size) {
            outputRead = (outputRead + 1) % outputQueue.size
            outputCount--
        }
        outputQueue[(outputRead + outputCount) % outputQueue.size] = value
        outputCount++
    }

    private fun popOutput(): Float {
        if (outputCount <= 0 || outputQueue.isEmpty()) return 0f
        val value = outputQueue[outputRead]
        outputRead = (outputRead + 1) % outputQueue.size
        outputCount--
        return value
    }

    private fun processBlock(wet: Float, dry: Float, gain: Float, preDelay: Int) {
        val k = kernel ?: return
        val sc = streamChannels
        val block = k.partitionSize
        val fftSize = k.fftSize
        val partitions = k.partitionCount
        val slot = writePartition
        val spectra = k.spectra
        val table = k.table
        val re = fftBufferRe
        val im = fftBufferIm

        // One forward FFT per input channel, stored in the partition ring.
        for (inputChannel in 0 until sc) {
            re.fill(0f); im.fill(0f)
            for (frame in 0 until block) re[frame] = pendingInput[frame * sc + inputChannel]
            table.fft(re, im, inverse = false)
            val destination = (inputChannel * partitions + slot) * fftSize * 2
            System.arraycopy(re, 0, inputHistory, destination, fftSize)
            System.arraycopy(im, 0, inputHistory, destination + fftSize, fftSize)
        }

        // One accumulated inverse FFT per output channel.
        for (outputChannel in 0 until sc) {
            re.fill(0f); im.fill(0f)
            for (inputChannel in 0 until sc) {
                val path = pathFor(inputChannel, outputChannel, k)
                if (path < 0) continue
                for (partition in 0 until partitions) {
                    var historySlot = slot - partition
                    if (historySlot < 0) historySlot += partitions
                    val x = (inputChannel * partitions + historySlot) * fftSize * 2
                    val h = (path * partitions + partition) * fftSize * 2
                    for (bin in 0 until fftSize) {
                        val xr = inputHistory[x + bin]
                        val xi = inputHistory[x + fftSize + bin]
                        val hr = spectra[h + bin]
                        val hi = spectra[h + fftSize + bin]
                        re[bin] += xr * hr - xi * hi
                        im[bin] += xr * hi + xi * hr
                    }
                }
            }
            table.fft(re, im, inverse = true)
            val channelOverlap = outputChannel * block
            for (frame in 0 until block) {
                val convolved = re[frame] + overlap[channelOverlap + frame]
                wetBlock[frame * sc + outputChannel] = if (convolved.isFinite()) convolved * gain else 0f
                overlap[channelOverlap + frame] = if (re[frame + block].isFinite()) re[frame + block] else 0f
            }
        }

        // Pre-delay on the wet path, then mix with the dry input and queue the output.
        for (frame in 0 until block) {
            for (channel in 0 until sc) {
                val index = frame * sc + channel
                val currentWet = wetBlock[index]
                var delayedWet = currentWet
                if (preDelay > 0) {
                    var readFrame = wetDelayWriteFrame - preDelay
                    if (readFrame < 0) readFrame += maxPreDelayFrames
                    delayedWet = wetDelay[readFrame * sc + channel]
                }
                wetDelay[wetDelayWriteFrame * sc + channel] = if (currentWet.isFinite()) currentWet else 0f
                val mixed = dry * pendingInput[index] + wet * delayedWet
                pushOutput(if (mixed.isFinite()) mixed else 0f)
            }
            wetDelayWriteFrame++
            if (wetDelayWriteFrame >= maxPreDelayFrames) wetDelayWriteFrame = 0
        }

        outputPrimed = true
        writePartition = (writePartition + 1) % partitions
        pendingFrames = 0
    }

    // Mono IR: the same kernel is applied to each channel (diagonal). Stereo IR: one kernel per
    // channel. Cross terms are never mixed.
    private fun pathFor(inputChannel: Int, outputChannel: Int, k: Kernel): Int =
        if (inputChannel == outputChannel) (if (k.pathCount == 1) 0 else outputChannel) else -1

    companion object {
        /** RawS's engine limit: 32768 IR frames (0.68 s at 48 kHz, 0.74 s at 44.1 kHz). */
        const val MAX_IR_FRAMES = 32_768
        private const val LIMITER_CEILING = 0.94f

        internal fun choosePartitionSize(irFrames: Int, pathCount: Int): Int {
            // Uniform partitioning keeps the realtime FFT fixed at 2*partitionSize.
            if (pathCount > 2) {
                if (irFrames <= 2048) return 512
                if (irFrames <= 8192) return 1024
                return 2048
            }
            if (irFrames <= 2048) return 256
            if (irFrames <= 8192) return 512
            return 1024
        }
    }

    /**
     * Resample [ir] to this convolver's sample rate (linear interpolation, as RawS's controller
     * does), cap it at [MAX_IR_FRAMES] and load it. Convenience wrapper for
     * [prepareIrToRate] + [loadIr]; use those two separately if you want to keep the prepared IR
     * around for a format change.
     */
    fun loadImpulseResponse(ir: ImpulseResponse): ConvolverLoadResult {
        val prepared = prepareIrToRate(ir, rate)
        val result = loadIr(prepared.samples, prepared.frames, prepared.channels)
        val totalTruncated = result.truncatedFrames + prepared.droppedFrames
        return ConvolverLoadResult(result.accepted, result.frames, totalTruncated, result.partitionSize, result.latencyFrames)
    }
}

/** An IR resampled and trimmed for a specific convolver. */
class PreparedIr(val samples: FloatArray, val frames: Int, val channels: Int, val droppedFrames: Int)

/**
 * Resample an IR to [targetRate] with linear interpolation and cap its length at
 * [FftConvolver.MAX_IR_FRAMES] frames. [PreparedIr.droppedFrames] reports frames dropped by that
 * cap (frames dropped by the 262144-frame source limit are reported by
 * [ImpulseResponse.truncatedFromFrames] instead).
 */
fun prepareIrToRate(ir: ImpulseResponse, targetRate: Int): PreparedIr {
    val sourceFrames = ir.frames.coerceAtMost(ir.samples.size / ir.channels)
    if (sourceFrames <= 0) return PreparedIr(FloatArray(0), 0, ir.channels, 0)
    val target = maxOf(8_000, targetRate)
    val resampledFrames = (sourceFrames.toDouble() * target / ir.sampleRate.toDouble()).roundToInt().coerceAtLeast(1)
    val targetFrames = minOf(resampledFrames, FftConvolver.MAX_IR_FRAMES)
    val dropped = resampledFrames - targetFrames
    if (ir.sampleRate == target) {
        return PreparedIr(ir.samples.copyOf(targetFrames * ir.channels), targetFrames, ir.channels, dropped)
    }
    val output = FloatArray(targetFrames * ir.channels)
    val sourcePerTarget = ir.sampleRate.toDouble() / target.toDouble()
    for (frame in 0 until targetFrames) {
        val position = frame * sourcePerTarget
        val leftFrame = floor(position).toInt().coerceIn(0, sourceFrames - 1)
        val rightFrame = (leftFrame + 1).coerceAtMost(sourceFrames - 1)
        val fraction = (position - leftFrame).toFloat()
        for (channel in 0 until ir.channels) {
            val a = ir.samples[leftFrame * ir.channels + channel]
            val b = ir.samples[rightFrame * ir.channels + channel]
            output[frame * ir.channels + channel] = a + (b - a) * fraction
        }
    }
    return PreparedIr(output, targetFrames, ir.channels, dropped)
}

private fun Float.finiteOrConv(default: Float): Float = if (isFinite()) this else default

/**
 * Iterative radix-2 FFT with precomputed twiddle and bit-reversal tables. Float precision as in
 * RawS, except the twiddles come from a table (no recurrent rotation, which accumulates error).
 */
internal class FftTable(size: Int) {
    val size: Int
    private val cosTable: FloatArray
    private val sinTable: FloatArray
    private val reversal: IntArray

    init {
        var n = 1
        while (n < size) n = n shl 1
        this.size = n
        val half = n / 2
        cosTable = FloatArray(half)
        sinTable = FloatArray(half)
        for (i in 0 until half) {
            val angle = -2.0 * PI * i / n
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
        reversal = IntArray(n)
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            reversal[i] = j
        }
    }

    /** In-place complex FFT of [re]/[im] (length [size]). Inverse includes the 1/N scaling. */
    fun fft(re: FloatArray, im: FloatArray, inverse: Boolean) {
        val n = size
        if (n <= 1) return
        for (i in 1 until n) {
            val j = reversal[i]
            if (i < j) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val stride = n / len
            var base = 0
            while (base < n) {
                var idx = 0
                for (k in 0 until half) {
                    val wr = cosTable[idx]
                    // Conjugate the twiddle for the inverse transform.
                    val wi = if (inverse) -sinTable[idx] else sinTable[idx]
                    idx += stride
                    val a = base + k
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    val lr = re[a]
                    val li = im[a]
                    re[a] = lr + xr
                    im[a] = li + xi
                    re[b] = lr - xr
                    im[b] = li - xi
                }
                base += len
            }
            len = len shl 1
        }
        if (inverse) {
            val scale = 1f / n
            for (i in 0 until n) {
                re[i] *= scale
                im[i] *= scale
            }
        }
    }
}
