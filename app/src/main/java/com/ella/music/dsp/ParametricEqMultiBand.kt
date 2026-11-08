/*
 * Ported from RawS-Music (https://github.com/QFDY-GZC/RawS-Music), licensed under Apache-2.0.
 * Kotlin reimplementation of its full parametric equalizer: the ParametricEQ / BiQuad classes in
 * dsp_engine.cpp plus PEQFilter.kt and PeqFilterJsonCodec.kt. See THIRD_PARTY_LICENSES.md.
 *
 * Unlike [ParametricEqualizer] (peaking filters only) this engine carries RawS's complete filter
 * set - Peak, Low Shelf, High Shelf, Low Pass, High Pass, Band Pass, Notch, Peak (Analog) - with
 * a per-band enabled flag, a preamp stage and a JSON band-list format that is compatible with
 * RawS's own export, so presets from RawS can be imported unchanged.
 */
package com.ella.music.dsp

import java.io.StringReader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Filter shapes supported by [ParametricEqMultiBand]. Ordinals match RawS's `FilterType.value`. */
enum class PeqFilterType(val value: Int) {
    PEAK(0),
    LOW_SHELF(1),
    HIGH_SHELF(2),
    LOW_PASS(3),
    HIGH_PASS(4),
    BAND_PASS(5),
    NOTCH(6),
    PEAK_ANALOG(7);

    companion object {
        /** RawS writes the enum name into its JSON; unknown names fall back to PEAK. */
        fun fromName(name: String?): PeqFilterType = entries.firstOrNull { it.name == name } ?: PEAK

        fun fromValue(value: Int): PeqFilterType = entries.firstOrNull { it.value == value } ?: PEAK

        /** Same labels RawS's `FilterType.displayName` shows. */
        fun displayName(type: PeqFilterType): String = when (type) {
            PEAK -> "Peak"
            LOW_SHELF -> "Low Shelf"
            HIGH_SHELF -> "High Shelf"
            LOW_PASS -> "Low Pass"
            HIGH_PASS -> "High Pass"
            BAND_PASS -> "Band Pass"
            NOTCH -> "Notch"
            PEAK_ANALOG -> "Peak (Analog)"
        }
    }
}

/**
 * One band of a [ParametricEqMultiBand].
 *
 * Defaults match RawS's `PEQFilter`: 1000 Hz, 0 dB, Q 1.414, disabled. [sanitized] applies the
 * ranges RawS uses when importing presets: 20..20000 Hz, -24..+24 dB, Q 0.05..24, with NaN or
 * infinite values replaced by the defaults. The engine additionally clamps the frequency to
 * 95 % of Nyquist.
 */
data class PeqBand(
    val type: PeqFilterType = PeqFilterType.PEAK,
    val frequency: Float = 1_000f,
    val gainDb: Float = 0f,
    val q: Float = 1.414f,
    val enabled: Boolean = false
) {
    fun sanitized(): PeqBand = PeqBand(
        type = type,
        frequency = frequency.finiteOr(1_000f).coerceIn(MIN_FREQUENCY, MAX_FREQUENCY),
        gainDb = gainDb.finiteOr(0f).coerceIn(MIN_GAIN_DB, MAX_GAIN_DB),
        q = q.finiteOr(1.414f).coerceIn(MIN_Q, MAX_Q),
        enabled = enabled
    )

    companion object {
        const val MIN_FILTERS = 10
        const val MAX_FILTERS = 40
        const val MIN_FREQUENCY = 20f
        const val MAX_FREQUENCY = 20_000f
        const val MIN_GAIN_DB = -24f
        const val MAX_GAIN_DB = 24f
        const val MIN_Q = 0.05f
        const val MAX_Q = 24f
        /** Ranges the RawS UI exposes (sanitizing still accepts the wider import ranges above). */
        val UI_GAIN_RANGE = -12f..12f
        val UI_Q_RANGE = 0.1f..10f

        private val STANDARD_10_BAND_FREQUENCIES = floatArrayOf(
            31.5f, 63f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f
        )

        /** Default centre frequencies for [count] bands: ISO octaves for 10, log-spaced 25 Hz..18 kHz otherwise. */
        fun defaultFrequencies(count: Int): FloatArray {
            val c = count.coerceIn(MIN_FILTERS, MAX_FILTERS)
            if (c == 10) return STANDARD_10_BAND_FREQUENCIES.copyOf()
            val minHz = 25.0
            val maxHz = 18_000.0
            return FloatArray(c) { i ->
                val t = i.toDouble() / (c - 1).toDouble()
                (minHz * (maxHz / minHz).pow(t)).toFloat()
            }
        }

        /** RawS's `PEQFilter.createDefaultBands`: all bands disabled at 0 dB so they cost no DSP. */
        fun createDefaultBands(count: Int = MIN_FILTERS): List<PeqBand> =
            defaultFrequencies(count).map { PeqBand(frequency = it, enabled = false) }
    }
}

/**
 * Encode/decode of a band list in RawS's `PeqFilterJsonCodec` format so presets exported from
 * RawS-Music can be imported directly. The canonical form is a JSON array of objects with exactly
 * the keys `type`, `frequency`, `gainDB`, `Q`, `enabled`, e.g.
 * `[{"type":"PEAK","frequency":1000.0,"gainDB":3.0,"Q":1.414,"enabled":true}]`.
 *
 * RawS's older obfuscated layout (keys `a`..`e`, type letters `h`..`n`) is accepted too. The
 * decoder is strict like RawS's: unknown keys, duplicate keys, more than 40 bands, non-finite
 * numbers and trailing content all throw [IllegalArgumentException]. Encoding uses no external
 * JSON library.
 */
object PeqBandJsonCodec {
    private val canonicalKeys = listOf("type", "frequency", "gainDB", "Q", "enabled")
    private val historicalKeys = listOf("a", "b", "c", "d", "e")
    private val historicalTypes = mapOf(
        "h" to PeqFilterType.PEAK,
        "i" to PeqFilterType.LOW_SHELF,
        "j" to PeqFilterType.HIGH_SHELF,
        "k" to PeqFilterType.LOW_PASS,
        "l" to PeqFilterType.HIGH_PASS,
        "m" to PeqFilterType.BAND_PASS,
        "n" to PeqFilterType.NOTCH
    )

    fun encode(bands: List<PeqBand>): String {
        val out = StringBuilder()
        out.append('[')
        bands.forEachIndexed { index, band ->
            require(band.frequency.isFinite() && band.gainDb.isFinite() && band.q.isFinite()) {
                "PEQ band parameters must be finite"
            }
            if (index > 0) out.append(',')
            out.append("{\"type\":\"").append(band.type.name)
                .append("\",\"frequency\":").append(jsonNumber(band.frequency))
                .append(",\"gainDB\":").append(jsonNumber(band.gainDb))
                .append(",\"Q\":").append(jsonNumber(band.q))
                .append(",\"enabled\":").append(band.enabled).append('}')
        }
        out.append(']')
        return out.toString()
    }

    /**
     * @throws IllegalArgumentException if [json] is not a RawS PEQ band array.
     */
    fun decode(json: String): List<PeqBand> {
        if (json.isBlank()) return emptyList()
        val parser = JsonParser(json)
        try {
            parser.skipWhitespace()
            require(parser.peek() == '[') { "PEQ data is not an array" }
            parser.expect('[')
            val result = ArrayList<PeqBand>()
            while (true) {
                parser.skipWhitespace()
                if (parser.peek() == ']') break
                require(result.size < PeqBand.MAX_FILTERS && parser.peek() == '{') { "Malformed PEQ entry" }
                val values = LinkedHashMap<String, Any>()
                parser.expect('{')
                while (true) {
                    parser.skipWhitespace()
                    if (parser.peek() == '}') break
                    val name = parser.readString()
                    require(name !in values) { "Duplicate PEQ field: $name" }
                    parser.expect(':')
                    values[name] = when (val c = parser.peek()) {
                        '"' -> parser.readString()
                        't', 'f' -> if (parser.readLiteral() == "true") java.lang.Boolean.TRUE else java.lang.Boolean.FALSE
                        in '0'..'9', '-' -> {
                            val d = parser.readNumber()
                            val f = d.toFloat()
                            require(f.isFinite()) { "PEQ number overflow" }
                            f
                        }
                        else -> throw IllegalArgumentException("Unexpected PEQ field type")
                    }
                    parser.skipWhitespace()
                    if (parser.peek() == ',') parser.advance() else break
                }
                parser.expect('}')
                result += decodeEntry(values)
                parser.skipWhitespace()
                if (parser.peek() == ',') {
                    parser.advance()
                } else {
                    break
                }
            }
            parser.expect(']')
            parser.skipWhitespace()
            require(parser.isAtEnd()) { "PEQ data has trailing content" }
            return result
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (error: Exception) {
            throw IllegalArgumentException("PEQ data format is invalid", error)
        }
    }

    private fun decodeEntry(values: LinkedHashMap<String, Any>): PeqBand {
        // RawS compares the exact key set; Gson's JsonObject preserves insertion order, so a
        // different order is also rejected there. Mirror that strictly.
        val keys = values.keys.toList()
        val historical = keys == historicalKeys
        require(historical || keys == canonicalKeys) { "PEQ fields incomplete or unrecognised" }
        val typeToken = values[if (historical) "a" else "type"] as? String
            ?: throw IllegalArgumentException("PEQ filter type is not a string")
        val type: PeqFilterType = PeqFilterType.entries.firstOrNull { it.name == typeToken }
            ?: (if (historical) historicalTypes[typeToken] else null)
            ?: throw IllegalArgumentException("Unknown PEQ filter type: $typeToken")
        fun numeric(key: String, oldKey: String): Float =
            (values[if (historical) oldKey else key] as? Float)
                ?: throw IllegalArgumentException("PEQ numeric field has wrong type: $key")
        val enabled = (values[if (historical) "e" else "enabled"] as? Boolean)
            ?: throw IllegalArgumentException("PEQ enabled field has wrong type")
        return PeqBand(
            type,
            numeric("frequency", "b"),
            numeric("gainDB", "c"),
            numeric("Q", "d"),
            enabled
        )
    }

    private fun jsonNumber(value: Float): String {
        // Gson prints floats such as 1000.0 with the trailing ".0"; match that so exports round-trip.
        val text = value.toString()
        return if (text.indexOf('.') < 0 && text.indexOf('E') < 0 && text != "Infinity" && text != "-Infinity") "$text.0" else text
    }

    /** Minimal strict JSON reader covering exactly the subset the codec accepts. */
    private class JsonParser(private val text: String) {
        private var position = 0

        fun isAtEnd(): Boolean = position >= text.length

        fun peek(): Char {
            if (position >= text.length) throw IllegalArgumentException("Unexpected end of PEQ data")
            return text[position]
        }

        fun skipWhitespace() {
            while (position < text.length && text[position].let { it == ' ' || it == '\t' || it == '\n' || it == '\r' }) position++
        }

        fun advance() {
            position++
        }

        fun expect(c: Char) {
            skipWhitespace()
            if (position >= text.length || text[position] != c) {
                throw IllegalArgumentException("Expected '$c' in PEQ data")
            }
            position++
        }

        fun readString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (position >= text.length) throw IllegalArgumentException("Unterminated string in PEQ data")
                val c = text[position++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        if (position >= text.length) throw IllegalArgumentException("Unterminated escape in PEQ data")
                        val e = text[position++]
                        out.append(
                            when (e) {
                                '"' -> '"'; '\\' -> '\\'; '/' -> '/'
                                'b' -> '\b'; 'f' -> '\u000C'; 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'
                                'u' -> {
                                    if (position + 4 > text.length) throw IllegalArgumentException("Bad unicode escape in PEQ data")
                                    val hex = text.substring(position, position + 4)
                                    position += 4
                                    hex.toInt(16).toChar()
                                }
                                else -> throw IllegalArgumentException("Bad escape in PEQ data")
                            }
                        )
                    }
                    else -> out.append(c)
                }
            }
        }

        fun readLiteral(): String {
            val start = position
            while (position < text.length && text[position].isLetter()) position++
            return text.substring(start, position)
        }

        fun readNumber(): Double {
            val start = position
            if (position < text.length && text[position] == '-') position++
            while (position < text.length && text[position].isDigit()) position++
            if (position < text.length && text[position] == '.') {
                position++
                while (position < text.length && text[position].isDigit()) position++
            }
            if (position < text.length && (text[position] == 'e' || text[position] == 'E')) {
                position++
                if (position < text.length && (text[position] == '+' || text[position] == '-')) position++
                while (position < text.length && text[position].isDigit()) position++
            }
            if (position == start) throw IllegalArgumentException("Malformed number in PEQ data")
            return try {
                text.substring(start, position).toDouble()
            } catch (error: NumberFormatException) {
                throw IllegalArgumentException("Malformed number in PEQ data", error)
            }
        }
    }
}

/**
 * Full parametric equalizer ported from RawS-Music's `ParametricEQ` (dsp_engine.cpp).
 *
 * The signal path is RawS's: preamp gain first, then every enabled band as a cascaded second-order
 * section, in band order. Bands are disabled by default and only enabled bands run, so a
 * 40-band configuration with no active band costs nothing (as in RawS). Parameter changes are
 * applied at the next `process()` call and crossfaded over
 * [SMOOTHING_MS] by running old and new coefficient sets in parallel, which avoids the step
 * a plain coefficient swap would put into the output when a slider is dragged.
 *
 * Thread note: RawS used atomics with a UI thread and an audio thread. In Halcyon the chain runs on
 * Media3's audio thread, so the setters are meant to be called from that thread; the internal
 * `pending` copies keep `process()` free of allocation if another thread sets values between calls.
 *
 * @param sampleRate processing sample rate in Hz (coerced to at least 8000)
 */
class ParametricEqMultiBand(sampleRate: Int) {
    private var rate = sampleRate.coerceAtLeast(8_000).toFloat()
    private var enabled = false
    private var preampDb = 0f

    /** Bands as last applied to the engine (already sanitized). */
    private var bands: List<PeqBand> = emptyList()
    private val enabledIndices = IntArray(PeqBand.MAX_FILTERS)
    private var enabledCount = 0

    // Two coefficient sets per band (A = current, B = previous) with per-channel state for each.
    private val coeffA = Array(PeqBand.MAX_FILTERS) { FloatArray(5) }
    private val coeffB = Array(PeqBand.MAX_FILTERS) { FloatArray(5) }
    private val stateA = Array(PeqBand.MAX_FILTERS) { Array(2) { FloatArray(4) } }
    private val stateB = Array(PeqBand.MAX_FILTERS) { Array(2) { FloatArray(4) } }
    private var smoothing = 0f
    private var smoothingActive = false
    private val oldEnabledScratch = BooleanArray(PeqBand.MAX_FILTERS)
    private var preampFrom = 1f
    private var preampTo = 1f
    private var preampSmooth = 0f
    private var preampSmoothActive = false

    // Pending values written by the setters; swapped in at the next process() or immediately.
    private var pendingBands: List<PeqBand>? = null
    private var pendingEnabled: Boolean? = null
    private var pendingPreamp: Float? = null

    init {
        coeffA.forEach { it[0] = 1f }
        coeffB.forEach { it[0] = 1f }
    }

    fun setEnabled(enabled: Boolean) {
        pendingEnabled = enabled
    }

    fun isEnabled(): Boolean = pendingEnabled ?: enabled

    /** Preamp in dB, RawS range -96..+12 (NaN/Infinity become 0). Applied before the bands. */
    fun setPreamp(gainDb: Float) {
        pendingPreamp = gainDb.finiteOr(0f).coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB)
    }

    fun getPreamp(): Float = pendingPreamp ?: preampDb

    /**
     * Replace the whole band list. Frequencies are Hz, gains dB, Q unitless; see [PeqBand.sanitized]
     * for the ranges. More than [PeqBand.MAX_FILTERS] bands are truncated. If the list is shorter
     * than [PeqBand.MIN_FILTERS] the engine simply runs the bands given.
     */
    fun setBands(bands: List<PeqBand>) {
        pendingBands = bands.take(PeqBand.MAX_FILTERS).map { it.sanitized() }
    }

    /**
     * Update one band in place. Index beyond the current band count appends a band (RawS allows
     * setting any of the 40 slots directly); an index at or beyond [PeqBand.MAX_FILTERS] is ignored.
     */
    fun setBand(index: Int, band: PeqBand) {
        if (index !in 0 until PeqBand.MAX_FILTERS) return
        val base = pendingBands ?: bands
        val next = ArrayList<PeqBand>(maxOf(base.size, index + 1))
        next.addAll(base)
        while (next.size < index) next += PeqBand()
        next += band.sanitized()
        pendingBands = next
    }

    fun getBand(index: Int): PeqBand? = (pendingBands ?: bands).getOrNull(index)

    fun getBandCount(): Int = (pendingBands ?: bands).size

    /** Bands currently applied by the engine (sanitized, after the last `process()`). */
    fun getBands(): List<PeqBand> = bands

    /** Remove the band at [index]; later bands shift down. Out-of-range indices are ignored. */
    fun removeBand(index: Int) {
        val base = pendingBands ?: bands
        if (index !in base.indices) return
        pendingBands = base.filterIndexed { i, _ -> i != index }
    }

    /** Remove all bands and reset the preamp to 0 dB, as RawS's `clearAll` does. */
    fun clearAll() {
        pendingBands = emptyList()
        pendingPreamp = 0f
    }

    fun reset() {
        stateA.forEach { it.forEach { s -> s.fill(0f) } }
        stateB.forEach { it.forEach { s -> s.fill(0f) } }
        smoothingActive = false
        smoothing = 0f
        preampFrom = preampTo
        preampSmooth = 0f
        preampSmoothActive = false
    }

    /** Latency: none. The EQ is a pure IIR cascade. */
    fun getLatencyFrames(): Int = 0

    /**
     * Process interleaved float PCM in place. Channels 0 and 1 are filtered; with more than two
     * channels the remaining channels pass through untouched. With `channels <= 0` nothing happens.
     */
    fun process(buffer: FloatArray, frames: Int, channels: Int) {
        applyPending()
        if (!enabled || frames <= 0 || channels <= 0) return
        val count = enabledCount
        val endFrame = minOf(frames, buffer.size / channels)
        val bandStep = 1f / (SMOOTHING_MS * 0.001f * rate)
        val crossfade = smoothingActive
        val rampPreamp = preampSmoothActive
        if (count == 0 && !crossfade && !rampPreamp && preampTo == 1f) return
        for (frame in 0 until endFrame) {
            var pre: Float
            if (rampPreamp) {
                val m = if (preampSmooth < 1f) (preampSmooth + bandStep).coerceAtMost(1f) else 1f
                preampSmooth = m
                pre = preampFrom + (preampTo - preampFrom) * m
            } else {
                pre = preampTo
            }
            if (crossfade) {
                val mix = if (smoothing < 1f) (smoothing + bandStep).coerceAtMost(1f) else 1f
                smoothing = mix
                for (channel in 0 until minOf(channels, 2)) {
                    val i = frame * channels + channel
                    val input = buffer[i].finiteOr(0f) * pre
                    var a = input
                    var b = input
                    for (f in 0 until count) {
                        val band = enabledIndices[f]
                        a = biquad(coeffA[band], stateA[band][channel], a)
                        b = biquad(coeffB[band], stateB[band][channel], b)
                    }
                    buffer[i] = a * mix + b * (1f - mix)
                }
            } else {
                for (channel in 0 until minOf(channels, 2)) {
                    val i = frame * channels + channel
                    var sample = buffer[i].finiteOr(0f) * pre
                    for (f in 0 until count) {
                        val band = enabledIndices[f]
                        sample = biquad(coeffA[band], stateA[band][channel], sample)
                    }
                    buffer[i] = sample
                }
            }
        }
        if (smoothing >= 1f) smoothingActive = false
        if (preampSmooth >= 1f) preampSmoothActive = false
    }

    /**
     * Total magnitude response in dB at [frequency] for the current bands, including the preamp.
     * Useful for drawing the EQ curve. Uses the exact coefficients the engine runs.
     */
    fun getMagnitudeDb(frequency: Float): Float {
        applyPending()
        var total = preampDb
        val w = 2.0 * PI * frequency / rate
        for (f in 0 until enabledCount) {
            total += magnitudeDb(coeffA[enabledIndices[f]], w).toFloat()
        }
        return total
    }

    /** Peak gain of the enabled bands in dB (0 or more), used for headroom decisions. */
    fun getFilterPeakDb(): Float {
        applyPending()
        var peak = 0f
        for (i in 0 until enabledCount) {
            val band = bands[enabledIndices[i]]
            val gain = band.gainDb
            if (gain > peak && band.type != PeqFilterType.NOTCH && band.type != PeqFilterType.LOW_PASS &&
                band.type != PeqFilterType.HIGH_PASS && band.type != PeqFilterType.BAND_PASS
            ) peak = gain
        }
        return peak
    }

    private fun applyPending() {
        val nextEnabled = pendingEnabled
        if (nextEnabled != null) {
            pendingEnabled = null
            if (!enabled && nextEnabled) reset()
            enabled = nextEnabled
        }
        val nextPreamp = pendingPreamp
        if (nextPreamp != null) {
            pendingPreamp = null
            if (nextPreamp != preampDb || !preampSmoothActive) {
                preampDb = nextPreamp
                val target = 10f.pow(nextPreamp / 20f)
                if (target != preampTo) {
                    // Start the new ramp from the gain that is audible right now.
                    preampFrom = if (preampSmoothActive) {
                        preampFrom + (preampTo - preampFrom) * preampSmooth
                    } else {
                        preampTo
                    }
                    preampTo = target
                    preampSmooth = 0f
                    preampSmoothActive = enabled
                }
            }
        }
        val nextBands = pendingBands
        if (nextBands != null) {
            pendingBands = null
            if (nextBands != bands) {
                installBands(nextBands)
            }
        }
    }

    private fun installBands(next: List<PeqBand>) {
        // Snapshot the running coefficient set and state into B so the crossfade blends from
        // whatever was audible a moment ago.
        val oldCount = bands.size
        for (band in 0 until PeqBand.MAX_FILTERS) {
            System.arraycopy(coeffA[band], 0, coeffB[band], 0, 5)
            for (channel in 0..1) System.arraycopy(stateA[band][channel], 0, stateB[band][channel], 0, 4)
            // Reset A to identity before designing so removed bands become pass-through.
            coeffA[band][0] = 1f; coeffA[band][1] = 0f; coeffA[band][2] = 0f; coeffA[band][3] = 0f; coeffA[band][4] = 0f
            for (channel in 0..1) stateA[band][channel].fill(0f)
        }
        // Remember which bands were audible before the index list is rebuilt.
        val wasEnabled = oldEnabledScratch
        java.util.Arrays.fill(wasEnabled, false)
        for (f in 0 until enabledCount) wasEnabled[enabledIndices[f]] = true

        bands = next
        var count = 0
        for (band in next.indices) {
            val p = next[band]
            design(coeffA[band], p)
            if (p.enabled) enabledIndices[count++] = band
        }
        enabledCount = count

        // Did anything change for a band the old or the new configuration actually runs?
        var changed = false
        for (band in 0 until maxOf(oldCount, next.size)) {
            val oldActive = band < oldCount && wasEnabled[band]
            val newActive = band < next.size && next[band].enabled
            if (!oldActive && !newActive) continue
            val a = coeffA[band]
            val b = coeffB[band]
            if (a[0] != b[0] || a[1] != b[1] || a[2] != b[2] || a[3] != b[3] || a[4] != b[4]) changed = true
        }
        if (changed && enabled) {
            smoothing = 0f
            smoothingActive = true
        } else {
            smoothingActive = false
        }
    }

    private fun design(c: FloatArray, p: PeqBand) {
        val nyquist = rate * 0.5f
        val frequency = p.frequency.coerceIn(10f, nyquist * 0.95f)
        when (p.type) {
            PeqFilterType.PEAK, PeqFilterType.PEAK_ANALOG -> designPeak(c, frequency, p.q, p.gainDb)
            PeqFilterType.LOW_SHELF -> designShelf(c, frequency, p.q, p.gainDb, low = true)
            PeqFilterType.HIGH_SHELF -> designShelf(c, frequency, p.q, p.gainDb, low = false)
            PeqFilterType.LOW_PASS -> designLowPass(c, frequency, p.q)
            PeqFilterType.HIGH_PASS -> designHighPass(c, frequency, p.q)
            PeqFilterType.BAND_PASS -> designBandPass(c, frequency, p.q, p.gainDb)
            PeqFilterType.NOTCH -> designNotch(c, frequency, p.q)
        }
    }

    private fun normalize(c: FloatArray, b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double) {
        c[0] = (b0 / a0).toFloat()
        c[1] = (b1 / a0).toFloat()
        c[2] = (b2 / a0).toFloat()
        c[3] = (a1 / a0).toFloat()
        c[4] = (a2 / a0).toFloat()
    }

    private fun designPeak(c: FloatArray, frequency: Float, q: Float, gainDb: Float) {
        val a = 10.0.pow(gainDb.toDouble() / 40.0)
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        normalize(
            c,
            1.0 + alpha * a, -2.0 * cosW0, 1.0 - alpha * a,
            1.0 + alpha / a, -2.0 * cosW0, 1.0 - alpha / a
        )
    }

    private fun designShelf(c: FloatArray, frequency: Float, q: Float, gainDb: Float, low: Boolean) {
        val a = 10.0.pow(gainDb.toDouble() / 40.0)
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        val sqrtA = sqrt(a)
        val twoSqrtAAlpha = 2.0 * sqrtA * alpha
        if (low) {
            normalize(
                c,
                a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha),
                2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0),
                a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha),
                (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha,
                -2.0 * ((a - 1.0) + (a + 1.0) * cosW0),
                (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha
            )
        } else {
            normalize(
                c,
                a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha),
                -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0),
                a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha),
                (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha,
                2.0 * ((a - 1.0) - (a + 1.0) * cosW0),
                (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha
            )
        }
    }

    private fun designLowPass(c: FloatArray, frequency: Float, q: Float) {
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        normalize(c, (1.0 - cosW0) / 2.0, 1.0 - cosW0, (1.0 - cosW0) / 2.0, 1.0 + alpha, -2.0 * cosW0, 1.0 - alpha)
    }

    private fun designHighPass(c: FloatArray, frequency: Float, q: Float) {
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val cosW0 = cos(w0)
        val alpha = sin(w0) / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        normalize(c, (1.0 + cosW0) / 2.0, -(1.0 + cosW0), (1.0 + cosW0) / 2.0, 1.0 + alpha, -2.0 * cosW0, 1.0 - alpha)
    }

    private fun designBandPass(c: FloatArray, frequency: Float, q: Float, gainDb: Float) {
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        // Faithful to RawS's setBP(altQ = false): numerator (sin w0 / 2, 0, -sin w0 / 2) times an
        // output gain of 10^(dB/20). Note that RawS labels this "constant 0 dB peak gain", but the
        // numerator sin(w0)/2 gives a centre gain of about Q (not 1), so a RawS band-pass set to
        // +6 dB with Q = 4 measures +12 dB at its centre. This port reproduces that exactly so
        // presets imported from RawS sound identical; getMagnitudeDb() reports the true response.
        val linearGain = 10.0.pow(gainDb.toDouble() / 20.0)
        normalize(
            c,
            (sinW0 / 2.0) * linearGain, 0.0, (-sinW0 / 2.0) * linearGain,
            1.0 + alpha, -2.0 * cosW0, 1.0 - alpha
        )
    }

    private fun designNotch(c: FloatArray, frequency: Float, q: Float) {
        val w0 = (2.0 * PI * frequency / rate).coerceIn(1.0e-8, 3.0013)
        val sinW0 = sin(w0)
        val cosW0 = cos(w0)
        val alpha = sinW0 / (2.0 * maxOf(q.toDouble(), 1.0e-8))
        // RawS deliberately ignores gain for a notch: it has unity pass-band gain.
        normalize(c, 1.0, -2.0 * cosW0, 1.0, 1.0 + alpha, -2.0 * cosW0, 1.0 - alpha)
    }

    private fun biquad(c: FloatArray, s: FloatArray, input: Float): Float {
        val output = c[0] * input + c[1] * s[0] + c[2] * s[1] - c[3] * s[2] - c[4] * s[3]
        if (!output.isFinite()) {
            s.fill(0f)
            return 0f
        }
        s[1] = s[0]
        s[0] = input
        s[3] = s[2]
        s[2] = output
        return output
    }

    private fun magnitudeDb(c: FloatArray, w: Double): Double {
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)
        val numRe = c[0] + c[1] * cosW + c[2] * cos2W
        val numIm = -(c[1] * sinW + c[2] * sin2W)
        val denRe = 1.0 + c[3] * cosW + c[4] * cos2W
        val denIm = -(c[3] * sinW + c[4] * sin2W)
        val numMag = sqrt(numRe * numRe + numIm * numIm)
        val denMag = sqrt(denRe * denRe + denIm * denIm)
        if (denMag < 1.0e-30) return 0.0
        return 20.0 * log10(numMag / denMag)
    }

    companion object {
        /** Length of the old/new coefficient crossfade after a parameter change. */
        const val SMOOTHING_MS = 8f
        const val PREAMP_MIN_DB = -96f
        const val PREAMP_MAX_DB = 12f
        const val LATENCY_FRAMES = 0
    }
}

/** Pure functions for [ParametricEqMultiBand] presets, kept separate so they can be used off the audio thread. */
object PeqPresets {
    private const val MARGIN_DB = 1f
    private const val TRIGGER_DB = 0.05f

    fun sanitizePreamp(value: Float): Float =
        if (value.isFinite()) value.coerceIn(ParametricEqMultiBand.PREAMP_MIN_DB, ParametricEqMultiBand.PREAMP_MAX_DB) else 0f

    /**
     * RawS's `resolvePeqHeadroom`: adds 1 dB of margin only when the requested preamp plus the
     * filter peak would still push the output above 0.05 dB, so an AutoEq-style negative preamp is
     * preserved rather than having the filter peak subtracted twice.
     */
    fun resolveHeadroom(requestedPreampDb: Float, filterPeakDb: Float): HeadroomDecision {
        val requested = sanitizePreamp(requestedPreampDb)
        val peak = if (filterPeakDb.isFinite()) filterPeakDb.coerceAtLeast(0f) else 0f
        val outputPeak = requested + peak
        val reduction = if (outputPeak > TRIGGER_DB) outputPeak + MARGIN_DB else 0f
        val effective = sanitizePreamp(requested - reduction)
        return HeadroomDecision(requested, peak, outputPeak, (requested - effective).coerceAtLeast(0f), effective)
    }

    data class HeadroomDecision(
        val requestedPreampDb: Float,
        val filterPeakDb: Float,
        val requestedOutputPeakDb: Float,
        val reductionDb: Float,
        val effectivePreampDb: Float
    )

    /** Import a RawS band list and apply RawS's automatic headroom to its preamp. */
    fun importJson(json: String, requestedPreampDb: Float = 0f): Pair<List<PeqBand>, Float> {
        val bands = PeqBandJsonCodec.decode(json)
        var peak = 0f
        for (band in bands) {
            if (!band.enabled) continue
            if (band.type == PeqFilterType.PEAK || band.type == PeqFilterType.PEAK_ANALOG ||
                band.type == PeqFilterType.LOW_SHELF || band.type == PeqFilterType.HIGH_SHELF
            ) peak = maxOf(peak, band.gainDb)
        }
        return bands to resolveHeadroom(requestedPreampDb, peak).effectivePreampDb
    }

    /** Merge bands up to [targetCount] as RawS's `normalizeBands` does: pad with default frequencies at 0 dB, disabled. */
    fun fitBands(bands: List<PeqBand>, targetCount: Int): List<PeqBand> {
        val target = targetCount.coerceIn(PeqBand.MIN_FILTERS, PeqBand.MAX_FILTERS)
        val sanitized = bands.take(PeqBand.MAX_FILTERS).map { it.sanitized() }
        if (sanitized.size == target) return sanitized
        if (sanitized.size > target) return sanitized.take(target)
        val defaults = PeqBand.createDefaultBands(target)
        val out = ArrayList<PeqBand>(target)
        out.addAll(sanitized)
        var nextDefault = 0
        while (out.size < target) {
            val candidate = defaults[nextDefault++]
            if (out.any { abs(it.frequency - candidate.frequency) < 1f }) {
                if (nextDefault >= defaults.size) break
                continue
            }
            out += candidate
        }
        while (out.size < target) out += PeqBand(frequency = 20_000f * (out.size + 1f) / (target + 1f))
        return out
    }
}

private fun Float.finiteOr(default: Float): Float = if (isFinite()) this else default
