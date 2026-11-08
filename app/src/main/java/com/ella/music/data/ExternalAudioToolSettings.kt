package com.ella.music.data

import org.json.JSONArray
import org.json.JSONObject

/** Launch task behavior shared by external metadata, lyric-timing and spectrum tools. */
enum class ExternalAudioToolLaunchMode(val value: Int) {
    CurrentTask(0),
    NewTask(1),
    NewTaskExcludeRecents(2);

    companion object {
        fun fromValue(value: Int): ExternalAudioToolLaunchMode =
            entries.firstOrNull { it.value == value } ?: CurrentTask
    }
}

/** A user-defined external audio tool target. */
data class ExternalAudioToolCustomApp(
    val id: String,
    val label: String,
    val packageName: String,
    val className: String
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("label", label)
        .put("package", packageName)
        .put("class", className)

    companion object {
        fun fromJson(json: JSONObject): ExternalAudioToolCustomApp? {
            val label = json.optString("label").trim()
            val packageName = json.optString("package").trim()
            val className = json.optString("class").trim()
            if (label.isEmpty() || packageName.isEmpty() || className.isEmpty()) return null
            val id = json.optString("id").trim().ifBlank {
                "custom_" + stableExternalAudioToolCustomId(label, packageName, className)
            }
            return ExternalAudioToolCustomApp(id, label, packageName, className)
        }
    }
}

fun stableExternalAudioToolCustomId(label: String, packageName: String, className: String): String {
    val hash = "$label|$packageName|$className".hashCode().toUInt().toString(16)
    return hash
}

fun encodeExternalAudioToolCustomApps(apps: List<ExternalAudioToolCustomApp>): String {
    val array = JSONArray()
    apps.forEach { array.put(it.toJson()) }
    return array.toString()
}

fun decodeExternalAudioToolCustomApps(raw: String): List<ExternalAudioToolCustomApp> {
    if (raw.isBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        buildList {
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.let(ExternalAudioToolCustomApp::fromJson)?.let(::add)
            }
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())
}

/** Ordered/enabled tool layout plus launch mode for one external-tool category. */
data class ExternalAudioToolConfig(
    val order: List<String>,
    val hidden: Set<String>,
    val launchMode: ExternalAudioToolLaunchMode
) {
    fun normalized(defaultOrder: List<String>): ExternalAudioToolConfig {
        val known = defaultOrder.toSet()
        val normalizedOrder = (order.filter { it in known } + defaultOrder).distinct()
        return copy(order = normalizedOrder, hidden = hidden.intersect(known))
    }

    fun visibleIds(defaultOrder: List<String>): List<String> =
        normalized(defaultOrder).let { it.order.filterNot(it.hidden::contains) }

    fun serialize(): String = JSONObject()
        .put("v", 1)
        .put("order", JSONArray().also { array -> order.forEach(array::put) })
        .put("hidden", JSONArray().also { array -> hidden.sorted().forEach(array::put) })
        .put("launchMode", launchMode.value)
        .toString()

    companion object {
        fun parse(
            raw: String,
            defaultOrder: List<String>,
            defaultLaunchMode: ExternalAudioToolLaunchMode
        ): ExternalAudioToolConfig {
            val trimmed = raw.trim()
            if (trimmed.startsWith("{")) {
                runCatching {
                    val json = JSONObject(trimmed)
                    fun stringList(name: String): List<String> {
                        val array = json.optJSONArray(name) ?: return emptyList()
                        return buildList {
                            for (index in 0 until array.length()) {
                                array.optString(index).trim().takeIf(String::isNotEmpty)?.let(::add)
                            }
                        }
                    }
                    return ExternalAudioToolConfig(
                        order = stringList("order"),
                        hidden = stringList("hidden").toSet(),
                        launchMode = ExternalAudioToolLaunchMode.fromValue(json.optInt("launchMode", defaultLaunchMode.value))
                    ).normalized(defaultOrder)
                }
            }

            // Legacy values were either blank/"ask_each_time" (show every option) or one fixed id.
            val legacyId = trimmed.takeUnless { it.isBlank() || it == "ask_each_time" }
            val hidden = if (legacyId == null || legacyId !in defaultOrder) {
                emptySet()
            } else {
                defaultOrder.filter { it != legacyId }.toSet()
            }
            return ExternalAudioToolConfig(
                order = defaultOrder,
                hidden = hidden,
                launchMode = defaultLaunchMode
            )
        }
    }
}
