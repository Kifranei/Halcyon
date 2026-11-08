/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of realtime_stem_separator.cpp (RealtimeStemSeparator).
 * See THIRD_PARTY_LICENSES.md.
 */
package com.ella.music.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp

/**
 * Realtime "stem emphasis" from RawS-Music's RealtimeStemSeparator.
 *
 * Despite the name this is not the AI stem separator (that one is the offline ONNX pipeline in
 * ai_separation_* and needs bundled model files). This is a small self-contained stereo
 * heuristic with no model dependency: it estimates the centred vocal from Mid/Side coherence and
 * frequency-split one-pole filters, then crossfades between a "vocals" mix (mostly centred
 * content, side mostly rejected) and an "instrumental" mix (the centre estimate subtracted from
 * the original), with bass preserved in both.
 *
 * Strength and mode are smoothed (28 ms / 45 ms) and the centre confidence has asymmetric
 * attack/release so stereo ambience does not chatter. Latency: none.
 *
 * @param sampleRate processing sample rate in Hz (at least 8000)
 */
class RealtimeStemEmphasis(sampleRate: Int) {
    enum class Mode(val value: Int) { VOCALS(0), INSTRUMENTAL(1);

        companion object {
            fun fromValue(value: Int): Mode = if (value == INSTRUMENTAL.value) INSTRUMENTAL else VOCALS
        }
    }

    private val rate = maxOf(sampleRate, 8_000)
    private val lowCoefficient = onePoleCoefficient(180f, rate)
    private val presenceCoefficient = onePoleCoefficient(7_200f, rate)
    private val wetCoefficient = smoothingCoefficient(28f, rate)
    private val modeCoefficient = smoothingCoefficient(45f, rate)
    private val confidenceAttack = smoothingCoefficient(8f, rate)
    private val confidenceRelease = smoothingCoefficient(65f, rate)

    private var enabled = false
    private var mode = Mode.VOCALS
    private var strength = 1f
    private var wet = 0f
    private var modeMix = 0f
    private var centerConfidence = 0f
    private var lowMid = 0f
    private var presenceMid = 0f

    fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    fun isEnabled(): Boolean = enabled

    /** True while the effect should stay in the chain (enabled or still fading out). */
    fun isActive(): Boolean = enabled || wet > 0.0001f

    fun setMode(mode: Int) {
        this.mode = Mode.fromValue(mode)
    }

    fun setMode(mode: Mode) {
        this.mode = mode
    }

    fun getMode(): Mode = mode

    /** Amount of the selected stem to apply, 0..1 (NaN becomes 0). */
    fun setStrength(strength: Float) {
        this.strength = if (strength.isFinite()) strength.coerceIn(0f, 1f) else 0f
    }

    fun getStrength(): Float = strength

    fun reset() {
        wet = 0f
        modeMix = if (mode == Mode.INSTRUMENTAL) 1f else 0f
        centerConfidence = 0f
        lowMid = 0f
        presenceMid = 0f
    }

    fun process(samples: FloatArray, frames: Int, channels: Int) {
        if (frames <= 0 || channels < 2) return
        val end = minOf(frames, samples.size / channels)
        val wetTarget = if (enabled) strength else 0f
        val modeTarget = if (mode == Mode.INSTRUMENTAL) 1f else 0f
        for (frame in 0 until end) {
            // RawS indexes the first two channels regardless of the channel count.
            val offset = frame * channels
            val left = samples[offset].finiteOrStem(0f)
            val right = samples[offset + 1].finiteOrStem(0f)
            val mid = 0.5f * (left + right)
            val side = 0.5f * (left - right)

            lowMid += lowCoefficient * (mid - lowMid)
            presenceMid += presenceCoefficient * (mid - presenceMid)

            // A centred source has strong Mid energy and little Side energy. Smooth asymmetrically
            // so stereo ambience does not chatter.
            val midEnergy = abs(mid)
            val sideEnergy = abs(side)
            val rawConfidence = ((midEnergy - sideEnergy * 0.72f) / (midEnergy + sideEnergy + 1e-6f)).coerceIn(0f, 1f)
            val confidenceCoefficient = if (rawConfidence > centerConfidence) confidenceAttack else confidenceRelease
            centerConfidence += confidenceCoefficient * (rawConfidence - centerConfidence)

            val vocalBand = presenceMid - lowMid
            val upperAir = mid - presenceMid
            val centerWeight = 0.18f + 0.82f * centerConfidence

            // Vocals keep a controlled amount of centred bass and air and reject decorrelated Side
            // content. Instrumental mode subtracts the same estimate and keeps low bass.
            val vocalCenter = vocalBand * centerWeight +
                lowMid * (0.30f + 0.25f * centerConfidence) +
                upperAir * (0.12f + 0.30f * centerConfidence)
            val vocalSide = side * (0.035f + 0.10f * (1f - centerConfidence))
            val vocalLeft = vocalCenter + vocalSide
            val vocalRight = vocalCenter - vocalSide

            val removableCenter = vocalBand * (0.18f + 0.80f * centerConfidence) +
                upperAir * (0.08f + 0.38f * centerConfidence)
            val instrumentalLeft = left - removableCenter
            val instrumentalRight = right - removableCenter

            wet += wetCoefficient * (wetTarget - wet)
            modeMix += modeCoefficient * (modeTarget - modeMix)

            val targetLeft = vocalLeft + (instrumentalLeft - vocalLeft) * modeMix
            val targetRight = vocalRight + (instrumentalRight - vocalRight) * modeMix
            samples[offset] = left + (targetLeft - left) * wet
            samples[offset + 1] = right + (targetRight - right) * wet
        }
    }

    companion object {
        fun onePoleCoefficient(cutoffHz: Float, sampleRate: Int): Float {
            val safeRate = maxOf(sampleRate, 8_000).toFloat()
            val safeCutoff = cutoffHz.coerceIn(10f, safeRate * 0.45f)
            return 1f - exp(-2.0 * PI * safeCutoff / safeRate).toFloat()
        }

        fun smoothingCoefficient(milliseconds: Float, sampleRate: Int): Float {
            val samples = maxOf(1f, milliseconds * 0.001f * maxOf(sampleRate, 8_000))
            return 1f - exp(-1.0 / samples).toFloat()
        }
    }
}

private fun Float.finiteOrStem(default: Float): Float = if (isFinite()) this else default
