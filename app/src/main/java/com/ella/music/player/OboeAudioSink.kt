package com.ella.music.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * A Media3 [AudioSink] that outputs decoded PCM through a native Oboe stream (AAudio / OpenSL ES)
 * instead of the Java AudioTrack used by DefaultAudioSink. The configured [processors] (EQ, output
 * format conversion) run inside an [AudioProcessingPipeline] followed by an on-demand
 * [SonicAudioProcessor] stage for speed/pitch changes before PCM is handed to Oboe.
 *
 * When speed == 1f and pitch == 1f, the Sonic stage is completely inactive and bypassed with zero
 * PCM modification or extra copies (preserving 1x bit-exact pass-through).
 *
 * [audioApi]: 1 = AAudio, 2 = OpenSL ES. [exclusive]: request exclusive sharing mode (USB / bit-perfect).
 */
@UnstableApi
@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
class OboeAudioSink internal constructor(
    private val audioApi: Int,
    private val exclusive: Boolean,
    processors: List<AudioProcessor>,
    private val deviceId: Int = 0,
    private val appContext: Context? = null,
    private val streamOpener: (
        (sampleRate: Int, channelCount: Int, encodingId: Int, exclusive: Boolean, deviceId: Int) -> OboeStreamHandle?
    )? = null
) : AudioSink {

    constructor(
        audioApi: Int,
        exclusive: Boolean,
        processors: List<AudioProcessor>,
        deviceId: Int = 0,
        appContext: Context? = null
    ) : this(audioApi, exclusive, processors, deviceId, appContext, null)

    private val sonicAudioProcessor = SonicAudioProcessor()
    private val preSonicFloatConverter = PreSonicFloatAudioProcessor()
    private val sonicStageProcessor = SonicStageAudioProcessor(sonicAudioProcessor)
    private val postSonicFormatConverter = PostSonicFormatAudioProcessor(preSonicFloatConverter)

    private val pipeline = AudioProcessingPipeline(
        ImmutableList.builder<AudioProcessor>()
            .addAll(processors)
            .add(preSonicFloatConverter)
            .add(sonicStageProcessor)
            .add(postSonicFormatConverter)
            .build()
    )

    private var listener: AudioSink.Listener? = null
    private var oboe: OboeStreamHandle? = null

    private var configuredFormat: Format? = null
    private var configuredInputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
    private var pipelineOutputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputSampleRate = 0
    private var outputChannelCount = 0
    private var outputEncoding = C.ENCODING_PCM_16BIT
    private var outputFrameSize = 4
    private var oboeEncodingId = 0

    private var pendingOutput: ByteBuffer? = null
    private var inFlightInputBuffer: ByteBuffer? = null
    private var directScratch: ByteBuffer = EMPTY

    private var startMediaTimeUs = C.TIME_UNSET
    private var framesSubmitted = 0L
    private var inputEnded = false
    private var playing = false

    private var volume = 1f
    private var audioAttributes = AudioAttributes.DEFAULT
    private var playbackParameters = PlaybackParameters.DEFAULT
    private var appliedPlaybackParameters = PlaybackParameters.DEFAULT
    private var pendingPlaybackParameters: PlaybackParameters? = null
    private var drainingForParametersChange = false
    private var skipSilenceEnabled = false

    private val checkpoints = ArrayDeque<MediaPositionCheckpoint>()
    private var activeCheckpoint: MediaPositionCheckpoint? = null

    /** Exposed for unit tests to verify Sonic activation state. */
    internal val isSonicActiveForTest: Boolean
        get() = sonicStageProcessor.isActive()

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int =
        if (MimeTypes.AUDIO_RAW == format.sampleMimeType && Util.isEncodingLinearPcm(format.pcmEncoding)) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        }

    @Throws(AudioSink.ConfigurationException::class)
    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        configuredFormat = inputFormat
        val inputAudioFormat = AudioProcessor.AudioFormat(
            inputFormat.sampleRate,
            inputFormat.channelCount,
            inputFormat.pcmEncoding
        )
        configuredInputAudioFormat = inputAudioFormat
        appliedPlaybackParameters = playbackParameters
        pendingPlaybackParameters = null

        val outputAudioFormat = try {
            configurePipeline(inputAudioFormat, appliedPlaybackParameters)
        } catch (e: AudioProcessor.UnhandledAudioFormatException) {
            throw AudioSink.ConfigurationException(e, inputFormat)
        }

        pipelineOutputFormat = outputAudioFormat
        applyOutputFormatFromPipeline(outputAudioFormat)

        oboe?.close()
        val output = openOboeOutput(outputSampleRate, outputChannelCount, oboeEncodingId)
            ?: throw AudioSink.ConfigurationException(
                if (exclusive) "USB exclusive / shared open failed" else "Unable to open Oboe output stream",
                inputFormat
            )
        oboe = output
        if (!playing) output.pause()
        resetPlaybackState()
    }

    override fun play() {
        playing = true
        oboe?.start()
    }

    override fun pause() {
        playing = false
        oboe?.pause()
    }

    override fun handleDiscontinuity() {
        startMediaTimeUs = C.TIME_UNSET
        activeCheckpoint = null
        checkpoints.clear()
        inFlightInputBuffer = null
    }

    @Throws(AudioSink.InitializationException::class, AudioSink.WriteException::class)
    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (oboe == null) return false
        val isRetry = inFlightInputBuffer === buffer
        if (!isRetry) {
            if (!buffer.hasRemaining()) return true

            if (pendingPlaybackParameters != null) {
                if (!applyPendingPlaybackParameters(presentationTimeUs)) {
                    return false
                }
            }

            if (startMediaTimeUs == C.TIME_UNSET) {
                startMediaTimeUs = presentationTimeUs
                checkpoints.clear()
                activeCheckpoint = MediaPositionCheckpoint(
                    playbackParameters = appliedPlaybackParameters,
                    mediaTimeUs = presentationTimeUs,
                    playoutPositionFrames = framesSubmitted
                )
            }
            inFlightInputBuffer = buffer
        }

        if (pipeline.isOperational) {
            if (!drainPipeline()) return false
            if (buffer.hasRemaining()) pipeline.queueInput(buffer)
            if (!drainPipeline()) return false
            if (!buffer.hasRemaining()) {
                inFlightInputBuffer = null
                return true
            }
            return false
        }
        val done = writeDirect(buffer)
        if (done) {
            inFlightInputBuffer = null
        }
        return done
    }

    @Throws(AudioSink.WriteException::class)
    override fun playToEndOfStream() {
        if (!inputEnded) {
            inputEnded = true
            if (pipeline.isOperational) pipeline.queueEndOfStream()
        }
        if (pipeline.isOperational) drainPipeline()
    }

    override fun isEnded(): Boolean = inputEnded && !hasPendingData()

    override fun hasPendingData(): Boolean {
        if (pendingOutput?.hasRemaining() == true) return true
        if (pipeline.isOperational && !pipeline.isEnded()) return true
        val read = oboe?.framesRead() ?: 0L
        return framesSubmitted > read
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        if (this.playbackParameters == playbackParameters) return
        this.playbackParameters = playbackParameters
        if (oboe == null || configuredInputAudioFormat == AudioProcessor.AudioFormat.NOT_SET) {
            appliedPlaybackParameters = playbackParameters
            return
        }
        pendingPlaybackParameters = playbackParameters
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    /**
     * Returns the playback speed of the PCM segment currently playing out at `oboe.framesRead()`.
     * Unlike [getPlaybackParameters], which must return the requested parameters per Media3's
     * [AudioSink] contract, this reflects queued-buffer lag until buffered frames drain past the
     * speed-change checkpoint.
     */
    internal fun activePlayoutSpeed(): Float {
        val output = oboe
        val base = activeCheckpoint
        if (output == null || base == null || startMediaTimeUs == C.TIME_UNSET) {
            return appliedPlaybackParameters.speed
        }
        val current = advanceActiveCheckpoint(output.framesRead().coerceAtLeast(0L)) ?: base
        return current.playbackParameters.speed
    }

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        this.skipSilenceEnabled = skipSilenceEnabled
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = audioAttributes

    override fun setAudioSessionId(audioSessionId: Int) {}

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {}

    override fun getAudioTrackBufferSizeUs(): Long = C.TIME_UNSET

    override fun enableTunnelingV21() {}

    override fun disableTunneling() {}

    override fun setVolume(volume: Float) {
        this.volume = volume
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val output = oboe ?: return AudioSink.CURRENT_POSITION_NOT_SET
        val baseCheckpoint = activeCheckpoint ?: return AudioSink.CURRENT_POSITION_NOT_SET
        if (startMediaTimeUs == C.TIME_UNSET || outputSampleRate <= 0) {
            return AudioSink.CURRENT_POSITION_NOT_SET
        }
        val framesRead = output.framesRead().coerceAtLeast(0L)
        val current = advanceActiveCheckpoint(framesRead) ?: baseCheckpoint
        val playoutFramesDelta = (framesRead - current.playoutPositionFrames).coerceAtLeast(0L)
        val playoutDurationUs = Util.sampleCountToDurationUs(playoutFramesDelta, outputSampleRate)
        val mediaDeltaUs = Util.getMediaDurationForPlayoutDuration(
            playoutDurationUs,
            current.playbackParameters.speed
        )
        var positionUs = current.mediaTimeUs + mediaDeltaUs
        val next = checkpoints.firstOrNull()
        if (next != null && positionUs > next.mediaTimeUs) {
            positionUs = next.mediaTimeUs
        }
        return positionUs
    }

    override fun flush() {
        val pending = pendingPlaybackParameters
        pendingOutput = null
        if (pending != null && configuredInputAudioFormat != AudioProcessor.AudioFormat.NOT_SET) {
            pendingPlaybackParameters = null
            appliedPlaybackParameters = pending
            val updatedFormat = configurePipeline(configuredInputAudioFormat, pending)
            if (updatedFormat != pipelineOutputFormat) {
                pipelineOutputFormat = updatedFormat
                applyOutputFormatFromPipeline(updatedFormat)
            }
        } else {
            pipeline.flush()
        }
        // Reopen the stream so getFramesRead() restarts from zero after a seek.
        val output = oboe
        if (output != null) {
            output.close()
            val opened = openOboeOutput(outputSampleRate, outputChannelCount, oboeEncodingId)
            if (opened != null) {
                oboe = opened
                if (!playing) opened.pause()
            } else {
                oboe = null
            }
        }
        resetPlaybackState()
    }

    override fun reset() {
        pipeline.reset()
        oboe?.close()
        oboe = null
        pendingOutput = null
        configuredFormat = null
        configuredInputAudioFormat = AudioProcessor.AudioFormat.NOT_SET
        pipelineOutputFormat = AudioProcessor.AudioFormat.NOT_SET
        pendingPlaybackParameters = null
        appliedPlaybackParameters = playbackParameters
        resetPlaybackState()
    }

    private fun configurePipeline(
        inputAudioFormat: AudioProcessor.AudioFormat,
        params: PlaybackParameters
    ): AudioProcessor.AudioFormat {
        val sonicEnabled = isSonicEnabledFor(params)
        preSonicFloatConverter.enabled = sonicEnabled
        sonicStageProcessor.enabled = sonicEnabled
        if (sonicEnabled) {
            sonicAudioProcessor.setSpeed(params.speed)
            sonicAudioProcessor.setPitch(params.pitch)
        } else {
            sonicAudioProcessor.setSpeed(1f)
            sonicAudioProcessor.setPitch(1f)
        }
        val configured = pipeline.configure(inputAudioFormat)
        pipeline.flush()
        return if (pipeline.isOperational) configured else inputAudioFormat
    }

    private fun applyOutputFormatFromPipeline(outputAudioFormat: AudioProcessor.AudioFormat) {
        outputSampleRate = outputAudioFormat.sampleRate
        outputChannelCount = outputAudioFormat.channelCount
        outputEncoding = outputAudioFormat.encoding
        oboeEncodingId = encodingToOboeId(outputEncoding)
        outputFrameSize = outputChannelCount * bytesPerSample(outputEncoding)
    }

    @Throws(AudioSink.WriteException::class)
    private fun applyPendingPlaybackParameters(presentationTimeUs: Long): Boolean {
        val newParams = pendingPlaybackParameters ?: return true

        // Before the first buffer is fed, apply directly without creating a checkpoint.
        if (activeCheckpoint == null) {
            val updatedFormat = reconfigurePipelineOrThrow(newParams)
            if (updatedFormat != pipelineOutputFormat) {
                reopenOboeForFormatChange(updatedFormat)
            }
            appliedPlaybackParameters = newParams
            pendingPlaybackParameters = null
            return true
        }

        if (newParams == appliedPlaybackParameters && !drainingForParametersChange) {
            pendingPlaybackParameters = null
            return true
        }

        if (pipeline.isOperational) {
            if (!drainingForParametersChange) {
                drainingForParametersChange = true
                pipeline.queueEndOfStream()
            }
            if (!drainPipeline()) return false
        }

        drainingForParametersChange = false
        val updatedFormat = reconfigurePipelineOrThrow(newParams)
        if (updatedFormat != pipelineOutputFormat) {
            reopenOboeForFormatChange(updatedFormat)
        }
        if (activeCheckpoint != null) {
            checkpoints.addLast(
                MediaPositionCheckpoint(
                    playbackParameters = newParams,
                    mediaTimeUs = presentationTimeUs,
                    playoutPositionFrames = framesSubmitted
                )
            )
        }
        appliedPlaybackParameters = newParams
        pendingPlaybackParameters = null
        return true
    }

    private fun reconfigurePipelineOrThrow(params: PlaybackParameters): AudioProcessor.AudioFormat {
        return try {
            configurePipeline(configuredInputAudioFormat, params)
        } catch (e: AudioProcessor.UnhandledAudioFormatException) {
            throw AudioSink.WriteException(
                -1,
                configuredFormat ?: Format.Builder().build(),
                false
            ).apply { initCause(e) }
        }
    }

    private fun reopenOboeForFormatChange(updatedFormat: AudioProcessor.AudioFormat) {
        pipelineOutputFormat = updatedFormat
        applyOutputFormatFromPipeline(updatedFormat)
        oboe?.close()
        val opened = openOboeOutput(outputSampleRate, outputChannelCount, oboeEncodingId)
        oboe = opened
        if (opened != null && !playing) opened.pause()
        framesSubmitted = 0L
        checkpoints.clear()
        activeCheckpoint = null
        startMediaTimeUs = C.TIME_UNSET
    }

    /**
     * Opens Oboe. For USB exclusive: request Exclusive at the **content** sample rate (bit-perfect),
     * verify SharingMode, and only then mark ExclusiveActive. If the HAL refuses Exclusive, fall
     * back to Shared still pinned to the DAC so playback continues, and mark ExclusiveFailed.
     */
    private fun openOboeOutput(sampleRate: Int, channelCount: Int, encodingId: Int): OboeStreamHandle? {
        streamOpener?.let { opener ->
            return opener(sampleRate, channelCount, encodingId, exclusive, deviceId)
        }

        if (!exclusive) {
            val output = OboeAudioOutput()
            return if (output.open(audioApi, sampleRate, channelCount, encodingId, exclusive = false, deviceId)) {
                output
            } else {
                null
            }
        }

        if (appContext == null || deviceId <= 0) {
            appContext?.let { context ->
                UsbExclusiveSession.markExclusiveFailed(deviceId, "USB DAC", "device-not-found")
                UsbExclusiveSession.log(context, "Exclusive unavailable: no USB output device — falling back to shared output")
            }
            val shared = OboeAudioOutput()
            return if (shared.open(
                    audioApi = audioApi,
                    sampleRate = sampleRate,
                    channelCount = channelCount,
                    encoding = encodingId,
                    exclusive = false,
                    deviceId = deviceId.takeIf { it > 0 } ?: 0
                )
            ) {
                shared
            } else {
                null
            }
        }

        val device = UsbExclusiveSession.resolveUsbDevice(appContext)
        val deviceName = device?.productName?.toString().orEmpty().ifBlank { "USB DAC" }
        UsbExclusiveSession.requestExclusiveFocus(appContext)
        val candidates = UsbExclusiveSession.exclusiveOpenCandidates(
            device = device,
            preferredRate = sampleRate,
            preferredChannels = channelCount,
            encodingId = encodingId
        )
        for ((rate, ch, enc) in candidates) {
            val output = OboeAudioOutput()
            val opened = output.open(
                audioApi = audioApi,
                sampleRate = rate,
                channelCount = ch,
                encoding = enc,
                exclusive = true,
                deviceId = deviceId
            )
            if (opened && output.isExclusive) {
                // Content rate must match — candidates only use preferredRate for exclusive.
                outputSampleRate = output.outputSampleRate().takeIf { it > 0 } ?: rate
                outputChannelCount = ch
                oboeEncodingId = enc
                val pcmEnc = when (enc) {
                    0 -> C.ENCODING_PCM_16BIT
                    1 -> C.ENCODING_PCM_24BIT
                    2 -> C.ENCODING_PCM_32BIT
                    3 -> C.ENCODING_PCM_FLOAT
                    else -> C.ENCODING_PCM_16BIT
                }
                outputEncoding = pcmEnc
                outputFrameSize = outputChannelCount * bytesPerSample(pcmEnc)
                UsbExclusiveSession.markExclusiveActive(deviceId, deviceName, outputSampleRate, outputChannelCount)
                UsbExclusiveSession.log(
                    appContext,
                    "Exclusive OK device=$deviceId rate=$outputSampleRate ch=$outputChannelCount enc=$enc"
                )
                return output
            }
            output.close()
        }

        UsbExclusiveSession.markExclusiveFailed(deviceId, deviceName, "hal-shared-or-unsupported")
        UsbExclusiveSession.log(appContext, "Exclusive FAILED device=$deviceId — falling back to Shared on DAC")
        val shared = OboeAudioOutput()
        return if (shared.open(audioApi, sampleRate, channelCount, encodingId, exclusive = false, deviceId = deviceId)) {
            shared
        } else {
            null
        }
    }

    private fun resetPlaybackState() {
        startMediaTimeUs = C.TIME_UNSET
        framesSubmitted = 0L
        inputEnded = false
        drainingForParametersChange = false
        inFlightInputBuffer = null
        checkpoints.clear()
        activeCheckpoint = null
    }

    /** Drains any pending output and everything the pipeline can currently produce. */
    @Throws(AudioSink.WriteException::class)
    private fun drainPipeline(): Boolean {
        while (true) {
            val pending = pendingOutput
            if (pending != null && pending.hasRemaining()) {
                if (!writeToOboe(pending)) return false
            }
            val next = pipeline.getOutput()
            if (!next.hasRemaining()) {
                pendingOutput = null
                return true
            }
            applyGain(next)
            pendingOutput = next
        }
    }

    @Throws(AudioSink.WriteException::class)
    private fun writeDirect(buffer: ByteBuffer): Boolean {
        if (!buffer.hasRemaining()) return true
        // Copy into a direct scratch when the input isn't direct OR when we must apply volume gain
        // (we must never modify the decoder's own buffer in place).
        val needsCopy = !buffer.isDirect || volume != 1f
        val toWrite = if (!needsCopy) {
            buffer
        } else {
            val remaining = buffer.remaining()
            if (directScratch.capacity() < remaining) {
                directScratch = ByteBuffer.allocateDirect(remaining).order(ByteOrder.nativeOrder())
            }
            directScratch.clear()
            directScratch.put(buffer.duplicate())
            directScratch.flip()
            applyGain(directScratch)
            directScratch
        }
        val startPos = toWrite.position()
        val done = writeToOboe(toWrite)
        val consumed = toWrite.position() - startPos
        if (needsCopy) {
            buffer.position(buffer.position() + consumed)
        }
        return done && !buffer.hasRemaining()
    }

    /** Scales the buffer's [position, limit) region in place by [volume], per PCM encoding. */
    private fun applyGain(buffer: ByteBuffer) {
        val v = volume
        if (v == 1f) return
        val previousOrder = buffer.order()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        var pos = buffer.position()
        val limit = buffer.limit()
        when (outputEncoding) {
            C.ENCODING_PCM_16BIT -> while (pos + 2 <= limit) {
                val scaled = (buffer.getShort(pos) * v).toInt().coerceIn(-32768, 32767)
                buffer.putShort(pos, scaled.toShort())
                pos += 2
            }
            C.ENCODING_PCM_32BIT -> while (pos + 4 <= limit) {
                val scaled = (buffer.getInt(pos) * v.toDouble()).toLong()
                    .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                buffer.putInt(pos, scaled.toInt())
                pos += 4
            }
            C.ENCODING_PCM_FLOAT -> while (pos + 4 <= limit) {
                buffer.putFloat(pos, (buffer.getFloat(pos) * v).coerceIn(-1f, 1f))
                pos += 4
            }
            C.ENCODING_PCM_24BIT -> while (pos + 3 <= limit) {
                var sample = (buffer.get(pos).toInt() and 0xFF) or
                    ((buffer.get(pos + 1).toInt() and 0xFF) shl 8) or
                    ((buffer.get(pos + 2).toInt() and 0xFF) shl 16)
                if (sample and 0x800000 != 0) sample = sample or -0x1000000
                val scaled = (sample * v).toInt().coerceIn(-8388608, 8388607)
                buffer.put(pos, (scaled and 0xFF).toByte())
                buffer.put(pos + 1, ((scaled shr 8) and 0xFF).toByte())
                buffer.put(pos + 2, ((scaled shr 16) and 0xFF).toByte())
                pos += 3
            }
        }
        buffer.order(previousOrder)
    }

    @Throws(AudioSink.WriteException::class)
    private fun writeToOboe(buffer: ByteBuffer): Boolean {
        val output = oboe ?: return false
        if (!buffer.hasRemaining()) return true
        val n = output.write(buffer, buffer.position(), buffer.remaining(), WRITE_TIMEOUT_NS)
        if (n < 0) {
            val recoverable = n == -2
            throw AudioSink.WriteException(n, configuredFormat ?: Format.Builder().build(), recoverable)
        }
        if (outputFrameSize > 0) framesSubmitted += n / outputFrameSize
        buffer.position(buffer.position() + n)
        return !buffer.hasRemaining()
    }

    private fun isSonicEnabledFor(params: PlaybackParameters): Boolean =
        abs(params.speed - 1f) >= SONIC_PARAMETER_EPSILON ||
            abs(params.pitch - 1f) >= SONIC_PARAMETER_EPSILON

    private fun encodingToOboeId(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 0
        C.ENCODING_PCM_24BIT -> 1
        C.ENCODING_PCM_32BIT -> 2
        C.ENCODING_PCM_FLOAT -> 3
        else -> 0
    }

    private fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> 1
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }

    private fun advanceActiveCheckpoint(framesRead: Long): MediaPositionCheckpoint? {
        while (checkpoints.isNotEmpty() && framesRead >= checkpoints.first().playoutPositionFrames) {
            activeCheckpoint = checkpoints.removeFirst()
        }
        return activeCheckpoint
    }

    private data class MediaPositionCheckpoint(
        val playbackParameters: PlaybackParameters,
        val mediaTimeUs: Long,
        val playoutPositionFrames: Long
    )

    /**
     * Converts non-Sonic integer PCM formats to [C.ENCODING_PCM_FLOAT] when Sonic is active,
     * because Media3's [SonicAudioProcessor] only supports 16-bit and Float32. 8-bit and 24-bit
     * integer PCM are converted losslessly, while 32-bit integer PCM is bridged via Float32 (24-bit
     * effective mantissa precision); 1.0x pass-through bypasses Sonic completely and stays bit-exact.
     */
    private class PreSonicFloatAudioProcessor : BaseAudioProcessor() {
        var enabled: Boolean = false
        var sourceEncoding: Int = C.ENCODING_INVALID
            private set

        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            if (!enabled ||
                inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            ) {
                sourceEncoding = C.ENCODING_INVALID
                return AudioProcessor.AudioFormat.NOT_SET
            }
            return when (inputAudioFormat.encoding) {
                C.ENCODING_PCM_8BIT,
                C.ENCODING_PCM_24BIT,
                C.ENCODING_PCM_32BIT -> {
                    sourceEncoding = inputAudioFormat.encoding
                    AudioProcessor.AudioFormat(
                        inputAudioFormat.sampleRate,
                        inputAudioFormat.channelCount,
                        C.ENCODING_PCM_FLOAT
                    )
                }
                else -> {
                    sourceEncoding = C.ENCODING_INVALID
                    throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
                }
            }
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val encoding = inputAudioFormat.encoding
            val bytesPerSample = when (encoding) {
                C.ENCODING_PCM_8BIT -> 1
                C.ENCODING_PCM_24BIT -> 3
                C.ENCODING_PCM_32BIT -> 4
                else -> return
            }
            val sampleCount = inputBuffer.remaining() / bytesPerSample
            if (sampleCount <= 0) return

            val previousOrder = inputBuffer.order()
            inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
            val output = replaceOutputBuffer(sampleCount * 4)
            var pos = inputBuffer.position()
            val end = pos + sampleCount * bytesPerSample
            when (encoding) {
                C.ENCODING_PCM_8BIT -> while (pos < end) {
                    val unsigned = inputBuffer.get(pos).toInt() and 0xFF
                    output.putFloat((unsigned - 128) / 128f)
                    pos += 1
                }
                C.ENCODING_PCM_24BIT -> while (pos < end) {
                    var sample = (inputBuffer.get(pos).toInt() and 0xFF) or
                        ((inputBuffer.get(pos + 1).toInt() and 0xFF) shl 8) or
                        ((inputBuffer.get(pos + 2).toInt() and 0xFF) shl 16)
                    if (sample and 0x800000 != 0) sample = sample or -0x1000000
                    output.putFloat(sample / 8388608f)
                    pos += 3
                }
                C.ENCODING_PCM_32BIT -> while (pos < end) {
                    output.putFloat((inputBuffer.getInt(pos) / 2147483648.0).toFloat())
                    pos += 4
                }
            }
            inputBuffer.position(end)
            inputBuffer.order(previousOrder)
            output.flip()
        }

        override fun onReset() {
            sourceEncoding = C.ENCODING_INVALID
        }
    }

    /**
     * Wraps [SonicAudioProcessor] so it is completely bypassed (without throwing
     * [AudioProcessor.UnhandledAudioFormatException] on 24/32-bit PCM) whenever speed == 1f and pitch == 1f.
     */
    private class SonicStageAudioProcessor(
        private val sonic: SonicAudioProcessor
    ) : AudioProcessor {
        var enabled: Boolean = false

        override fun getDurationAfterProcessorApplied(durationUs: Long): Long =
            if (enabled) sonic.getDurationAfterProcessorApplied(durationUs) else durationUs

        override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
            if (enabled) sonic.configure(inputAudioFormat) else AudioProcessor.AudioFormat.NOT_SET

        override fun isActive(): Boolean = enabled && sonic.isActive()

        override fun queueInput(inputBuffer: ByteBuffer) {
            if (enabled) sonic.queueInput(inputBuffer)
        }

        override fun queueEndOfStream() {
            if (enabled) sonic.queueEndOfStream()
        }

        override fun getOutput(): ByteBuffer =
            if (enabled) sonic.getOutput() else AudioProcessor.EMPTY_BUFFER

        override fun isEnded(): Boolean = !enabled || sonic.isEnded()

        override fun flush() {
            flush(AudioProcessor.StreamMetadata.DEFAULT)
        }

        override fun flush(streamMetadata: AudioProcessor.StreamMetadata) {
            if (enabled) {
                sonic.flush(streamMetadata)
            } else {
                sonic.reset()
            }
        }

        override fun reset() {
            sonic.reset()
        }
    }

    /** Restores the target integer PCM encoding after Sonic processing when [PreSonicFloatAudioProcessor] was active. */
    private class PostSonicFormatAudioProcessor(
        private val preConverter: PreSonicFloatAudioProcessor
    ) : BaseAudioProcessor() {
        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
            val targetEncoding = preConverter.sourceEncoding
            if (targetEncoding == C.ENCODING_INVALID) {
                return AudioProcessor.AudioFormat.NOT_SET
            }
            if (inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) {
                throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
            }
            return AudioProcessor.AudioFormat(
                inputAudioFormat.sampleRate,
                inputAudioFormat.channelCount,
                targetEncoding
            )
        }

        override fun queueInput(inputBuffer: ByteBuffer) {
            val targetEncoding = outputAudioFormat.encoding
            val targetBytesPerSample = when (targetEncoding) {
                C.ENCODING_PCM_8BIT -> 1
                C.ENCODING_PCM_24BIT -> 3
                C.ENCODING_PCM_32BIT -> 4
                else -> return
            }
            val sampleCount = inputBuffer.remaining() / 4
            if (sampleCount <= 0) return

            val output = replaceOutputBuffer(sampleCount * targetBytesPerSample)
                .order(ByteOrder.LITTLE_ENDIAN)
            var pos = inputBuffer.position()
            val end = pos + sampleCount * 4
            when (targetEncoding) {
                C.ENCODING_PCM_8BIT -> while (pos < end) {
                    val sample = inputBuffer.getFloat(pos).coerceIn(-1f, 1f)
                    val quantized = ((sample * 128f).roundToInt().coerceIn(-128, 127) + 128).toByte()
                    output.put(quantized)
                    pos += 4
                }
                C.ENCODING_PCM_24BIT -> while (pos < end) {
                    val sample = inputBuffer.getFloat(pos).coerceIn(-1f, 1f)
                    val quantized = (sample * 8388608f).roundToInt().coerceIn(-8388608, 8388607)
                    output.put((quantized and 0xFF).toByte())
                    output.put(((quantized shr 8) and 0xFF).toByte())
                    output.put(((quantized shr 16) and 0xFF).toByte())
                    pos += 4
                }
                C.ENCODING_PCM_32BIT -> while (pos < end) {
                    val sample = inputBuffer.getFloat(pos).coerceIn(-1f, 1f)
                    val quantized = (sample.toDouble() * 2147483648.0).roundToLong()
                        .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                        .toInt()
                    output.putInt(quantized)
                    pos += 4
                }
            }
            inputBuffer.position(end)
            output.flip()
        }
    }

    companion object {
        // Bound blocking writes so a stalled/disconnected device can't wedge the audio thread.
        private const val WRITE_TIMEOUT_NS = 200_000_000L
        private const val SONIC_PARAMETER_EPSILON = 1.0e-4f
        private val EMPTY: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    }
}
