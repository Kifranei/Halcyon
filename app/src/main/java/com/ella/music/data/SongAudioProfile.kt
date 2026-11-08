package com.ella.music.data

import com.ella.music.player.AudioEffectSettings
import com.ella.music.player.FIXED_EQ_BAND_COUNT
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-song audio settings for "independent equalizer per song" mode (#eq-per-song).
 *
 * A song keeps its own equalizer curve, master gain and volume. Only the fields the user has
 * actually overridden for that song are stored; everything else falls back to the global setting,
 * so changing the global default still reaches songs that were never individually adjusted.
 * All gain values are stored in the same scaled integers as [AudioEffectSettings].
 */
data class SongAudioProfile(
    /** Per-band gain in millibels, or null when the song follows the global curve. */
    val bandLevelsMb: List<Int>? = null,
    /** Master gain in tenths of a dB; null follows the global master gain setting. */
    val masterGainTenthsDb: Int? = null,
    /** Whether the equalizer is active for this song; null follows the global switch. */
    val eqEnabled: Boolean? = null,
    /**
     * Volume for this song in percent of the app volume (0..150); null follows the normal volume.
     * The name is deliberately explicit because this is the one field that is not an EQ setting.
     */
    val volumePercent: Int? = null
) {
    val isEmpty: Boolean
        get() = bandLevelsMb == null && masterGainTenthsDb == null && eqEnabled == null && volumePercent == null

    fun toJson(): String = JSONObject().apply {
        bandLevelsMb?.let { bands -> put("bands", JSONArray(bands)) }
        masterGainTenthsDb?.let { put("gain", it) }
        eqEnabled?.let { put("on", it) }
        volumePercent?.let { put("vol", it) }
    }.toString()

    companion object {
        fun parse(raw: String?): SongAudioProfile? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val json = JSONObject(raw)
                val bands = json.optJSONArray("bands")?.let { array ->
                    List(FIXED_EQ_BAND_COUNT) { index -> array.optInt(index, 0) }
                }
                SongAudioProfile(
                    bandLevelsMb = bands,
                    masterGainTenthsDb = if (json.has("gain")) json.optInt("gain") else null,
                    eqEnabled = if (json.has("on")) json.optBoolean("on") else null,
                    volumePercent = if (json.has("vol")) json.optInt("vol").coerceIn(0, MAX_VOLUME_PERCENT) else null
                )
            }.getOrNull()
        }

        /** Upper bound for a per-song volume, relative to the app volume. */
        const val MAX_VOLUME_PERCENT = 150
    }
}

/** Stable identity of a song for per-song settings: path, size and modification time. */
internal fun songAudioProfileKey(path: String, fileSize: Long, dateModified: Long): String =
    "$path|$fileSize|$dateModified"

internal fun encodeSongAudioProfiles(profiles: Map<String, SongAudioProfile>): String = JSONObject().apply {
    profiles.forEach { (key, profile) -> put(key, profile.toJson()) }
}.toString()

internal fun decodeSongAudioProfiles(raw: String?): Map<String, SongAudioProfile> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val json = JSONObject(raw)
        buildMap {
            json.keys().forEach { key ->
                SongAudioProfile.parse(json.optString(key))?.let { put(key, it) }
            }
        }
    }.getOrDefault(emptyMap())
}
