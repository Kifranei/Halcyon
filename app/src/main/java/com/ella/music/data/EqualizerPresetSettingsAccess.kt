package com.ella.music.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ella.music.player.AudioEffectSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/** A saved custom equalizer preset. Built-in presets are not stored, only user-created ones are. */
data class EqCustomPreset(
    val id: Long,
    val name: String,
    val bandLevelsMb: List<Int>,
    val eqQ: Int? = null,
    val masterGainTenthsDb: Int? = null
)

/** Whether every song shares one equalizer or each song can keep its own. */
enum class SongAudioMode(val value: Int) {
    /** All songs use the global equalizer settings. */
    Shared(0),
    /** A song with its own saved profile uses it; other songs fall back to the shared settings. */
    PerSong(1);

    companion object {
        fun fromValue(value: Int): SongAudioMode = if (value == PerSong.value) PerSong else Shared
    }
}

/**
 * Saved equalizer presets and per-song audio profiles.
 *
 * Kept apart from [AudioEffectSettingsAccess] on purpose: that interface backs up and publishes one
 * global snapshot, and per-song data must not change its shape or its backup keys.
 */
interface EqualizerPresetSettingsAccess {
    val eqCustomPresets: Flow<List<EqCustomPreset>>
    val songAudioMode: Flow<SongAudioMode>
    /** Every stored profile, keyed by the song identity built by [songAudioProfileKey]. */
    val songAudioProfiles: Flow<Map<String, SongAudioProfile>>

    suspend fun saveEqCustomPreset(name: String, bandLevelsMb: List<Int>, eqQ: Int?, masterGainTenthsDb: Int?): Long
    suspend fun renameEqCustomPreset(id: Long, name: String)
    /** Overwrites the preset's curve with the values currently in use. */
    suspend fun updateEqCustomPreset(id: Long, bandLevelsMb: List<Int>, eqQ: Int?, masterGainTenthsDb: Int?)
    suspend fun deleteEqCustomPreset(id: Long)
    suspend fun setSongAudioMode(mode: SongAudioMode)

    /** Stores the profile for one song. An empty profile removes the song's entry. */
    suspend fun setSongAudioProfile(
        key: String,
        profile: SongAudioProfile
    )

    /** Reads one song's profile without subscribing. */
    suspend fun songAudioProfile(key: String): SongAudioProfile?
}

internal class EqualizerPresetSettingsAccessImpl(private val context: Context) : EqualizerPresetSettingsAccess {

    override val eqCustomPresets: Flow<List<EqCustomPreset>> =
        context.dataStore.data.map { decodeEqCustomPresets(it[KEY_EQ_CUSTOM_PRESETS]) }

    override val songAudioMode: Flow<SongAudioMode> =
        context.dataStore.data.map { SongAudioMode.fromValue(it[KEY_SONG_AUDIO_MODE] ?: 0) }
    override val songAudioProfiles: Flow<Map<String, SongAudioProfile>> =
        context.dataStore.data.map { decodeSongAudioProfiles(it[KEY_SONG_AUDIO_PROFILES]) }

    override suspend fun saveEqCustomPreset(
        name: String,
        bandLevelsMb: List<Int>,
        eqQ: Int?,
        masterGainTenthsDb: Int?
    ): Long {
        val cleanName = name.trim().ifBlank { DEFAULT_PRESET_NAME }
        var assignedId = 0L
        context.dataStore.edit { prefs ->
            val existing = decodeEqCustomPresets(prefs[KEY_EQ_CUSTOM_PRESETS])
            // The same name means the same preset: saving again replaces its curve instead of
            // piling up duplicates.
            val id = existing.firstOrNull { it.name.equals(cleanName, ignoreCase = true) }?.id
                ?: ((existing.maxOfOrNull { it.id } ?: 0L) + 1L)
            assignedId = id
            val updated = existing.filterNot { it.id == id } +
                EqCustomPreset(id, cleanName, bandLevelsMb.normalizedBands(), eqQ, masterGainTenthsDb)
            prefs[KEY_EQ_CUSTOM_PRESETS] = encodeEqCustomPresets(updated.sortedBy { it.id })
        }
        return assignedId
    }

    override suspend fun renameEqCustomPreset(id: Long, name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return
        context.dataStore.edit { prefs ->
            val updated = decodeEqCustomPresets(prefs[KEY_EQ_CUSTOM_PRESETS]).map {
                if (it.id == id) it.copy(name = cleanName) else it
            }
            prefs[KEY_EQ_CUSTOM_PRESETS] = encodeEqCustomPresets(updated)
        }
    }

    override suspend fun updateEqCustomPreset(
        id: Long,
        bandLevelsMb: List<Int>,
        eqQ: Int?,
        masterGainTenthsDb: Int?
    ) {
        context.dataStore.edit { prefs ->
            val updated = decodeEqCustomPresets(prefs[KEY_EQ_CUSTOM_PRESETS]).map {
                if (it.id == id) it.copy(
                    bandLevelsMb = bandLevelsMb.normalizedBands(),
                    eqQ = eqQ,
                    masterGainTenthsDb = masterGainTenthsDb
                ) else it
            }
            prefs[KEY_EQ_CUSTOM_PRESETS] = encodeEqCustomPresets(updated)
        }
    }

    override suspend fun deleteEqCustomPreset(id: Long) {
        context.dataStore.edit { prefs ->
            val updated = decodeEqCustomPresets(prefs[KEY_EQ_CUSTOM_PRESETS]).filterNot { it.id == id }
            if (updated.isEmpty()) prefs.remove(KEY_EQ_CUSTOM_PRESETS)
            else prefs[KEY_EQ_CUSTOM_PRESETS] = encodeEqCustomPresets(updated)
        }
    }

    override suspend fun setSongAudioMode(mode: SongAudioMode) {
        context.dataStore.edit { it[KEY_SONG_AUDIO_MODE] = mode.value }
    }

    override suspend fun setSongAudioProfile(key: String, profile: SongAudioProfile) {
        if (key.isBlank()) return
        context.dataStore.edit { prefs ->
            val existing = decodeSongAudioProfiles(prefs[KEY_SONG_AUDIO_PROFILES]).toMutableMap()
            if (profile.isEmpty) existing.remove(key) else existing[key] = profile
            if (existing.isEmpty()) prefs.remove(KEY_SONG_AUDIO_PROFILES)
            else prefs[KEY_SONG_AUDIO_PROFILES] = encodeSongAudioProfiles(existing)
        }
    }

    override suspend fun songAudioProfile(key: String): SongAudioProfile? =
        decodeSongAudioProfiles(context.dataStore.data.first()[KEY_SONG_AUDIO_PROFILES])[key]

    companion object {
        val KEY_EQ_CUSTOM_PRESETS = stringPreferencesKey("eq_custom_presets")
        val KEY_SONG_AUDIO_MODE = intPreferencesKey("song_audio_mode")
        val KEY_SONG_AUDIO_PROFILES = stringPreferencesKey("song_audio_profiles")
        const val DEFAULT_PRESET_NAME = "Custom"
    }
}

/** Preference keys for saved presets and per-song profiles, for backup and restore. */
object EqualizerPresetKeys {
    val KEY_EQ_CUSTOM_PRESETS = EqualizerPresetSettingsAccessImpl.KEY_EQ_CUSTOM_PRESETS
    val KEY_SONG_AUDIO_MODE = EqualizerPresetSettingsAccessImpl.KEY_SONG_AUDIO_MODE
    val KEY_SONG_AUDIO_PROFILES = EqualizerPresetSettingsAccessImpl.KEY_SONG_AUDIO_PROFILES
}

private fun List<Int>.normalizedBands(): List<Int> =
    List(com.ella.music.player.FIXED_EQ_BAND_COUNT) { index -> getOrElse(index) { 0 } }

internal fun encodeEqCustomPresets(presets: List<EqCustomPreset>): String = JSONArray().apply {
    presets.forEach { preset ->
        put(
            JSONObject()
                .put("id", preset.id)
                .put("name", preset.name)
                .put("bands", JSONArray(preset.bandLevelsMb))
                .put("q", preset.eqQ ?: JSONObject.NULL)
                .put("gain", preset.masterGainTenthsDb ?: JSONObject.NULL)
        )
    }
}.toString()

internal fun decodeEqCustomPresets(raw: String?): List<EqCustomPreset> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                val json = array.optJSONObject(index) ?: continue
                val name = json.optString("name").trim()
                if (name.isEmpty()) continue
                val bands = json.optJSONArray("bands")?.let { values ->
                    List(com.ella.music.player.FIXED_EQ_BAND_COUNT) { i -> values.optInt(i, 0) }
                } ?: List(com.ella.music.player.FIXED_EQ_BAND_COUNT) { 0 }
                add(
                    EqCustomPreset(
                        id = json.optLong("id", index + 1L),
                        name = name,
                        bandLevelsMb = bands,
                        eqQ = if (json.isNull("q")) null else json.optInt("q").takeIf { it != 0 },
                        masterGainTenthsDb = if (json.isNull("gain")) null else json.optInt("gain")
                    )
                )
            }
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}

/** Resolves the settings a song plays with. */
object SongAudioResolver {
    /**
     * The global snapshot overlaid with the song's own profile. In shared mode, or for a song that
     * has no profile, this is the global snapshot unchanged.
     */
    fun resolve(global: AudioEffectSettings, profile: SongAudioProfile?, mode: SongAudioMode): AudioEffectSettings {
        if (mode == SongAudioMode.Shared || profile == null) return global
        return global.copy(
            eqEnabled = profile.eqEnabled ?: global.eqEnabled,
            eqBandLevelsMb = profile.bandLevelsMb ?: global.eqBandLevelsMb,
            eqPreset = if (profile.bandLevelsMb != null) AudioEffectSettings.PRESET_CUSTOM else global.eqPreset,
            masterGainEnabled = if (profile.masterGainTenthsDb != null) true else global.masterGainEnabled,
            masterGainTenthsDb = profile.masterGainTenthsDb ?: global.masterGainTenthsDb
        )
    }
}
