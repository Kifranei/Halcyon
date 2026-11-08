/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of experimental_gain.cpp / ExperimentalGainController.kt.
 * See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import kotlin.math.abs
import kotlin.math.pow

/**
 * RawS-Music's "experimental" master gain: a pure make-up gain of 0..+30 dB followed by a static
 * soft-clip waveshaper. It has no level detector and no time constants; the shaper is the
 * polynomial p(u) = u + u^2 - u^3 applied above a knee of 0.82, which keeps unit slope at the
 * knee and reaches the ceiling with zero slope so there is no hard-clip corner. It is meant to sit
 * last in the chain (after the limiter) so the limiter does not fight it.
 *
 * The gain change is ramped over [SMOOTHING_MS] so dragging the slider does not step the output.
 *
 * @param sampleRate processing sample rate in Hz (at least 8000)
 */
class ExperimentalGain(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private var enabled = false
    private var gainDb = 0f
    private var currentGain = 1f
    private var targetGain = 1f
    private val step = 1f / (SMOOTHING_MS * 0.001f * rate)

    fun setEnabled(enabled: Boolean) {
        if (this.enabled && !enabled) {
            // Fade back to unity rather than dropping the gain instantly.
            targetGain = 1f
        } else if (!this.enabled && enabled) {
            targetGain = 10f.pow(gainDb / 20f)
        }
        this.enabled = enabled
    }

    fun isEnabled(): Boolean = enabled

    /** Gain in dB, clamped to 0..+30 (NaN/Infinity become 0). Values <= 0 bypass processing. */
    fun setGainDb(gainDb: Float) {
        this.gainDb = gainDb.finiteOrGain(0f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)
        targetGain = if (enabled) 10f.pow(this.gainDb / 20f) else 1f
    }

    fun getGainDb(): Float = gainDb

    fun reset() {
        currentGain = 1f
        targetGain = if (enabled) 10f.pow(gainDb / 20f) else 1f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || frames <= 0 || channels <= 0) return
        val count = minOf(frames * channels, samples.size)
        if (gainDb <= 0.0001f && currentGain == 1f && targetGain == 1f) return
        var gain = currentGain
        val target = targetGain
        for (i in 0 until count) {
            val delta = target - gain
            gain = if (abs(delta) <= step) target else gain + kotlin.math.sign(delta) * step
            samples[i] = softClip(samples[i].finiteOrGain(0f) * gain)
        }
        currentGain = gain
    }

    companion object {
        const val MIN_GAIN_DB = 0f
        const val MAX_GAIN_DB = 30f
        const val SMOOTHING_MS = 20f
        private const val KNEE = 0.82f

        /** RawS's static waveshaper, exposed for tests. */
        fun softClip(sample: Float): Float {
            if (!sample.isFinite()) return 0f
            val magnitude = abs(sample)
            if (magnitude <= KNEE) return sample
            if (magnitude >= 1f) return kotlin.math.sign(sample)
            val u = (magnitude - KNEE) / (1f - KNEE)
            val shaped = KNEE + (1f - KNEE) * (u + u * u - u * u * u)
            return kotlin.math.sign(sample) * shaped
        }
    }
}

private fun Float.finiteOrGain(default: Float): Float = if (isFinite()) this else default
