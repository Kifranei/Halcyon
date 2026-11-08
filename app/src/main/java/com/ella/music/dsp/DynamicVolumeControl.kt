/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of android_dvc_processor.cpp with the properties RawS exposes on
 * PlaybackDspProcessor.kt (androidDvcEnabled / androidDvcGain / androidNoDvcHeadroomDb).
 * The mono-output stage that ends RawS's chain is in MonoOutput.kt.
 * See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import kotlin.math.abs
import kotlin.math.pow

/**
 * Dynamic volume control gain stage, the first block in RawS's chain.
 *
 * RawS's DVC splits volume into two parts: Android's system volume is set to a coarse step and
 * this stage applies the fine-grained remainder as a linear gain inside the DSP chain. Only the
 * DSP part lives here; the system-volume half is RawS's player architecture and is not ported.
 *
 * Behaviour reproduced from AndroidDvcProcessor:
 *  - When enabled, the applied gain ramps linearly to [targetGain] (0..1 linear) over 20 ms.
 *  - When disabled, the gain ramps to the "no-DVC headroom" gain, 10^(headroomDb/20) with
 *    headroomDb in -24..0 dB (default -6 dB). So even with DVC off the stage stays active and
 *    keeps headroom for later gain-bearing effects; `isEnabled()` is true in that case too.
 *  - The ramp moves by 1 / (20 ms * sampleRate) per sample, so a full 0 -> 1 sweep takes 20 ms.
 *
 * @param sampleRate processing sample rate in Hz (at least 8000)
 */
class DynamicVolumeControl(sampleRate: Int) {
    private val rate = sampleRate.coerceAtLeast(8_000)
    private var enabled = false
    private var targetGain = 1f
    private var noDvcGain = DEFAULT_NO_DVC_HEADROOM_DB.let { 10f.pow(it / 20f) }
    private var currentGain = 1f

    /** Enable (true: apply [gain]) or disable (false: apply the no-DVC headroom). */
    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    fun isEnabled(): Boolean = enabled || noDvcGain < 0.99999f

    /** Fine gain, linear 0..1 (NaN/Infinity become 1). Only used while enabled. */
    fun setTargetGain(gain: Float) {
        targetGain = if (gain.isFinite()) gain.coerceIn(0f, 1f) else 1f
    }

    /** Headroom kept when DVC is off, in dB, clamped to -24..0 (NaN/Infinity become -6). */
    fun setNoDvcHeadroomDb(gainDb: Float) {
        val safeDb = if (gainDb.isFinite()) gainDb.coerceIn(MIN_HEADROOM_DB, MAX_HEADROOM_DB) else DEFAULT_NO_DVC_HEADROOM_DB
        noDvcGain = 10f.pow(safeDb / 20f)
    }

    fun getTargetGain(): Float = targetGain

    fun getNoDvcHeadroomDb(): Float = 20f * kotlin.math.log10(noDvcGain.toDouble()).toFloat()

    /** Drop the ramp and jump straight to the current target gain. */
    fun reset() {
        currentGain = if (enabled) targetGain else noDvcGain
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (frames <= 0 || channels <= 0) return
        val target = if (enabled) targetGain else noDvcGain
        val count = minOf(frames * channels, samples.size)
        val maxStep = 1f / (RAMP_MS * 0.001f * rate)
        var gain = currentGain
        for (i in 0 until count) {
            val delta = target - gain
            gain = if (abs(delta) <= maxStep) target else gain + kotlin.math.sign(delta) * maxStep
            samples[i] *= gain
        }
        currentGain = gain
    }

    companion object {
        /** Length of a full-scale gain ramp. */
        const val RAMP_MS = 20f
        const val MIN_HEADROOM_DB = -24f
        const val MAX_HEADROOM_DB = 0f
        const val DEFAULT_NO_DVC_HEADROOM_DB = -6f
    }
}
