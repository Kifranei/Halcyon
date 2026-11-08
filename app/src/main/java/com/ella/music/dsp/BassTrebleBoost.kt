/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of the BassBoost and TrebleBoost classes in dsp_engine.cpp, with the
 * parameter ranges of BassBoostController.kt / TrebleBoostController.kt. See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * How these differ from Halcyon's ShelfEqualizer (DspEffects.kt): there is no drive/saturation
 * stage in RawS's boosts. They are a single second-order RBJ shelf per module - a low shelf for the
 * bass boost and a high shelf for the treble boost - with a fixed Butterworth Q of 0.707, RawS's
 * own corner-frequency ranges (bass 50..500 Hz, treble 2000..16000 Hz) and a +/-12 dB gain range.
 * ShelfEqualizer instead drives the corner with a slope parameter and a shared Q, so the two are
 * kept separate to reproduce RawS's exact response. Both boosts skip processing entirely at 0 dB.
 */

private fun Float.finiteOrShelf(default: Float): Float = if (isFinite()) this else default

/** Internal shared implementation of a single RBJ shelf with coefficient crossfading. */
private class ShelfBoost(sampleRate: Int, private val low: Boolean) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private var enabled = false
    private var gainDb = 0f
    private var frequency = if (low) 100f else 8_000f
    private var designed = false

    // A = current coefficients, B = previous coefficients for the crossfade; per-channel state.
    private val coeffA = FloatArray(5)
    private val coeffB = FloatArray(5)
    private val stateA = Array(2) { FloatArray(4) }
    private val stateB = Array(2) { FloatArray(4) }
    private var mix = 1f
    private val step = 1f / (SMOOTHING_MS * 0.001f * rate)

    init {
        coeffA[0] = 1f
        coeffB[0] = 1f
    }

    fun setParams(enabled: Boolean, gainDb: Float, frequencyHz: Float) {
        val nextGain = gainDb.finiteOrShelf(0f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        val nextFrequency = frequencyHz.finiteOrShelf(if (low) 100f else 8_000f)
            .coerceIn(if (low) MIN_BASS_FREQUENCY else MIN_TREBLE_FREQUENCY, if (low) MAX_BASS_FREQUENCY else MAX_TREBLE_FREQUENCY)
        val enabling = !this.enabled && enabled
        this.enabled = enabled
        if (nextGain != this.gainDb || nextFrequency != this.frequency) {
            this.gainDb = nextGain
            this.frequency = nextFrequency
            if (designed) {
                System.arraycopy(coeffA, 0, coeffB, 0, 5)
                for (channel in 0..1) System.arraycopy(stateA[channel], 0, stateB[channel], 0, 4)
                mix = 0f
            }
            design(coeffA, nextFrequency, nextGain)
            designed = true
        }
        if (enabling || !enabled) reset()
    }

    fun reset() {
        stateA.forEach { it.fill(0f) }
        stateB.forEach { it.fill(0f) }
        mix = 1f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || !designed || gainDb == 0f || frames <= 0 || channels <= 0) return
        val end = minOf(frames, samples.size / channels)
        if (mix < 1f) {
            for (frame in 0 until end) {
                val m = (mix + step).coerceAtMost(1f)
                mix = m
                for (channel in 0 until minOf(channels, 2)) {
                    val i = frame * channels + channel
                    val input = samples[i].finiteOrShelf(0f)
                    val a = biquad(coeffA, stateA[channel], input)
                    val b = biquad(coeffB, stateB[channel], input)
                    samples[i] = a * m + b * (1f - m)
                }
            }
        } else {
            for (frame in 0 until end) {
                for (channel in 0 until minOf(channels, 2)) {
                    val i = frame * channels + channel
                    samples[i] = biquad(coeffA, stateA[channel], samples[i].finiteOrShelf(0f))
                }
            }
        }
    }

    private fun design(c: FloatArray, frequency: Float, gain: Float) {
        val a = 10.0.pow(gain.toDouble() / 40.0)
        val nyquist = rate * 0.5f
        val w0 = (2.0 * PI * frequency.coerceIn(10f, nyquist * 0.95f) / rate).coerceIn(1.0e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * Q)
        val sqrtA = sqrt(a)
        val twoSqrtAAlpha = 2.0 * sqrtA * alpha
        if (low) {
            normalize(c,
                a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
                a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
                (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
                -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
                (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
        } else {
            normalize(c,
                a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
                a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
                (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
                2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
                (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
        }
    }

    private fun normalize(c: FloatArray, b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        c[0] = (b0 / a0).toFloat(); c[1] = (b1 / a0).toFloat(); c[2] = (b2 / a0).toFloat()
        c[3] = (a1 / a0).toFloat(); c[4] = (a2 / a0).toFloat()
    }

    private fun biquad(c: FloatArray, s: FloatArray, input: Float): Float {
        val output = c[0] * input + c[1] * s[0] + c[2] * s[1] - c[3] * s[2] - c[4] * s[3]
        if (!output.isFinite()) {
            s.fill(0f)
            return 0f
        }
        s[1] = s[0]; s[0] = input; s[3] = s[2]; s[2] = output
        return output
    }

    companion object {
        const val SMOOTHING_MS = 8f
        const val MIN_GAIN_DB = -12f
        const val MAX_GAIN_DB = 12f
        const val MIN_BASS_FREQUENCY = 50f
        const val MAX_BASS_FREQUENCY = 500f
        const val MIN_TREBLE_FREQUENCY = 2_000f
        const val MAX_TREBLE_FREQUENCY = 16_000f
        /** RawS's fixed Butterworth Q for both boosts. */
        const val Q = 0.707
    }
}

/**
 * RawS-Music's BassBoost: a second-order low shelf at a user-set corner frequency.
 *
 * @param sampleRate processing sample rate in Hz
 */
class BassBoost(sampleRate: Int) {
    private val shelf = ShelfBoost(sampleRate, low = true)

    /**
     * @param enabled when false the audio passes through untouched
     * @param gainDb shelf gain in dB, clamped to -12..+12 (0 dB bypasses processing)
     * @param frequencyHz corner frequency in Hz, clamped to 50..500 (default 100)
     */
    fun setParams(enabled: Boolean, gainDb: Float, frequencyHz: Float) = shelf.setParams(enabled, gainDb, frequencyHz)

    fun reset() = shelf.reset()

    fun process(samples: FloatArray, frames: Int, channels: Int) = shelf.process(samples, frames, channels)

    companion object {
        const val MIN_GAIN_DB = ShelfBoost.MIN_GAIN_DB
        const val MAX_GAIN_DB = ShelfBoost.MAX_GAIN_DB
        const val MIN_FREQUENCY = ShelfBoost.MIN_BASS_FREQUENCY
        const val MAX_FREQUENCY = ShelfBoost.MAX_BASS_FREQUENCY
        const val DEFAULT_GAIN_DB = 0f
        const val DEFAULT_FREQUENCY = 100f
    }
}

/**
 * RawS-Music's TrebleBoost: a second-order high shelf at a user-set corner frequency.
 *
 * @param sampleRate processing sample rate in Hz
 */
class TrebleBoost(sampleRate: Int) {
    private val shelf = ShelfBoost(sampleRate, low = false)

    /**
     * @param enabled when false the audio passes through untouched
     * @param gainDb shelf gain in dB, clamped to -12..+12 (0 dB bypasses processing)
     * @param frequencyHz corner frequency in Hz, clamped to 2000..16000 (default 8000)
     */
    fun setParams(enabled: Boolean, gainDb: Float, frequencyHz: Float) = shelf.setParams(enabled, gainDb, frequencyHz)

    fun reset() = shelf.reset()

    fun process(samples: FloatArray, frames: Int, channels: Int) = shelf.process(samples, frames, channels)

    companion object {
        const val MIN_GAIN_DB = ShelfBoost.MIN_GAIN_DB
        const val MAX_GAIN_DB = ShelfBoost.MAX_GAIN_DB
        const val MIN_FREQUENCY = ShelfBoost.MIN_TREBLE_FREQUENCY
        const val MAX_FREQUENCY = ShelfBoost.MAX_TREBLE_FREQUENCY
        const val DEFAULT_GAIN_DB = 0f
        const val DEFAULT_FREQUENCY = 8_000f
    }
}
