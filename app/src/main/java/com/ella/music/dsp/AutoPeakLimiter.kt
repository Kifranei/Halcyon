/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of auto_peak_limiter.cpp (scalar path; the ARM NEON path uses different
 * fixed steps and is not reproduced). See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import kotlin.math.abs
import kotlin.math.log10

/**
 * RawS-Music's automatic linked peak limiter ("compressor" in its UI).
 *
 * Differences from Halcyon's existing [PeakLimiter] (DspOutputEffects.kt), which is why this is a
 * separate faithful port rather than a reuse:
 *  - Envelope steps are fixed linear increments, not time constants: the gain moves by 1/128 per
 *    frame toward a lower target and 1/8192 per frame toward a higher one. Because the steps are
 *    per frame the timing depends on the sample rate: a full release takes 8192 frames, about
 *    170 ms at 48 kHz and 93 ms at 88.2 kHz. [PeakLimiter] instead uses 1.5 ms / 150 ms
 *    exponential coefficients.
 *  - Ceiling is 1.0 (not 0.98), optionally raised to 1/masterGain when float extended dynamic
 *    range is enabled, so a later master-gain stage stays safe.
 *  - Exposes the current gain reduction in dB for a meter ([getCurrentGainReductionDb]).
 *  - No lookahead in either limiter: both attack within the same frame, so a single sample can
 *    still exceed the ceiling before the gain reaches its target on the following samples.
 *
 * Channel linking is the same in both: the peak across all channels drives one shared gain.
 *
 * @param sampleRate processing sample rate in Hz; only stored, as the steps are per frame
 */
class AutoPeakLimiter(sampleRate: Int) {
    private var sampleRate = sampleRate.coerceAtLeast(1)
    private var enabled = false
    private var floatExtendedDynamicRange = false
    private var masterGainLinear = 1f
    private var currentGain = 1f
    private var targetGain = 1f
    private var currentGainReductionDb = 0f

    fun setSampleRate(sampleRate: Int) {
        if (sampleRate <= 0 || sampleRate == this.sampleRate) return
        this.sampleRate = sampleRate
        reset()
    }

    fun setEnabled(enabled: Boolean) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        reset()
    }

    fun isEnabled(): Boolean = enabled

    /**
     * Select the float extended-dynamic-range ceiling. Off: ceiling 1.0. On: ceiling
     * 1 / [masterGain] (1000 when the master gain is near zero), so a later master stage is safe.
     */
    fun setFloatExtendedDynamicRange(enabled: Boolean) {
        floatExtendedDynamicRange = enabled
    }

    /** Master gain, linear 0..1000 (NaN/Infinity become 1). Only used with extended range. */
    fun setMasterGainLinear(gain: Float) {
        masterGainLinear = if (gain.isFinite()) gain.coerceIn(0f, 1_000f) else 1f
    }

    fun reset() {
        currentGain = 1f
        targetGain = 1f
        currentGainReductionDb = 0f
    }

    /** Gain reduction currently applied, in dB (0 when not limiting). */
    fun getCurrentGainReductionDb(): Float = currentGainReductionDb

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || frames <= 0 || channels <= 0) return
        val end = minOf(frames, samples.size / channels)
        val ceiling = resolvedCeiling()
        var current = currentGain
        var target = targetGain
        for (frame in 0 until end) {
            val base = frame * channels
            var peak = 0f
            for (channel in 0 until channels) {
                val sample = samples[base + channel]
                if (sample.isFinite()) peak = maxOf(peak, abs(sample))
            }
            if (peak > ceiling) {
                target = minOf(target, ceiling / maxOf(peak, EPSILON))
            } else if (target < 1f) {
                target = minOf(1f, target + RELEASE_STEP)
            }
            if (current > target) {
                current = maxOf(target, current - ATTACK_STEP)
            } else if (current < target) {
                current = minOf(target, current + RELEASE_STEP)
            }
            for (channel in 0 until channels) {
                val sample = samples[base + channel]
                samples[base + channel] = (if (sample.isFinite()) sample else 0f) * current
            }
        }
        currentGain = current
        targetGain = target
        currentGainReductionDb = if (current < 1f) -20f * log10(maxOf(current, EPSILON).toDouble()).toFloat() else 0f
    }

    private fun resolvedCeiling(): Float {
        if (!floatExtendedDynamicRange) return FIXED_CEILING
        return if (masterGainLinear > SILENT_MASTER_GAIN) 1f / masterGainLinear else SILENT_DYNAMIC_CEILING
    }

    companion object {
        const val FIXED_CEILING = 1f
        const val ATTACK_STEP = 1f / 128f
        const val RELEASE_STEP = 1f / 8192f
        private const val SILENT_MASTER_GAIN = 0.001f
        private const val SILENT_DYNAMIC_CEILING = 1_000f
        private const val EPSILON = 1e-12f
    }
}
