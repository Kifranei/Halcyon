/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of mono_output_processor.cpp / MonoOutputController.kt.
 * See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

/**
 * Folds the final stereo signal to mono without changing its level (RawS's MonoOutputProcessor,
 * the last block in its chain so no later stereo stage can undo the choice).
 *
 * Channels 0 and 1 are replaced by their average; any further channels are left untouched. With
 * a single channel nothing happens. Non-finite input samples count as 0. The class holds no
 * filter state, so toggling it is click-free apart from the intended stereo collapse.
 */
class MonoOutput {
    private var enabled = false

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    fun isEnabled(): Boolean = enabled

    /** Present for API symmetry with the other DSP classes; this stage has no state. */
    fun reset() {}

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (!enabled || frames <= 0 || channels < 2) return
        val end = minOf(frames, samples.size / channels)
        for (frame in 0 until end) {
            val index = frame * channels
            val left = samples[index].finiteOrMono(0f)
            val right = samples[index + 1].finiteOrMono(0f)
            val mono = (left + right) * 0.5f
            samples[index] = mono
            samples[index + 1] = mono
        }
    }
}

private fun Float.finiteOrMono(default: Float): Float = if (isFinite()) this else default
