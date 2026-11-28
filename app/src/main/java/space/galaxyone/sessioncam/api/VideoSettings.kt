package space.galaxyone.sessioncam.api

import org.json.JSONArray
import org.json.JSONObject

/**
 * The video settings the connected camera offers (plus its beep volume), read from its own
 * /gp/gpControl description, so names, values and allowed combinations match its firmware.
 */
class VideoSettings(val settings: List<Setting>, private val rules: List<Rule>) {

    data class Option(val value: Int, val label: String)
    data class Setting(val id: Int, val name: String, val options: List<Option>)

    /** While every condition (setting id → value) holds, [blocked] values of [settingId] aren't available. */
    data class Rule(val conditions: Map<Int, Int>, val settingId: Int, val blocked: Set<Int>)

    /** The options of [setting] that are valid with the camera's [current] values. */
    fun allowed(setting: Setting, current: Map<Int, Int>): List<Option> {
        val active = rules.filter { rule ->
            rule.settingId == setting.id && rule.conditions.all { (id, value) -> current[id] == value }
        }
        return setting.options.filter { option -> active.none { option.value in it.blocked } }
    }

    companion object {
        /** "Video Sub Mode" (video or looping). It's changed with a different command from the rest. */
        const val SUB_MODE = 68

        /** The power-on default sub mode, which would only duplicate [SUB_MODE] in the list. */
        private const val DEFAULT_SUB_MODE = 1

        /** Beep volume, which the camera lists under its setup settings. */
        private const val BEEPS = 56

        fun parse(json: JSONObject): VideoSettings {
            val modes = json.getJSONArray("modes").objects()
            fun settingsOf(mode: String) =
                modes.firstOrNull { it.optString("path_segment") == mode }?.getJSONArray("settings")?.objects().orEmpty()
            val video = settingsOf("video").filter { it.getInt("id") != DEFAULT_SUB_MODE }
            val beeps = settingsOf("setup").filter { it.getInt("id") == BEEPS }
            val settings = (video + beeps)
                .map { s ->
                    Setting(
                        s.getInt("id"),
                        s.getString("display_name"),
                        s.getJSONArray("options").objects().map { Option(it.getInt("value"), it.getString("display_name")) },
                    )
                }
            val rules = json.optJSONArray("filters")?.objects().orEmpty().map { f ->
                val blacklist = f.getJSONObject("blacklist")
                val blocked = blacklist.getJSONArray("values")
                Rule(
                    f.getJSONArray("activated_by").objects()
                        .associate { it.getInt("setting_id") to it.getInt("setting_value") },
                    blacklist.getInt("setting_id"),
                    (0 until blocked.length()).map { blocked.getInt(it) }.toSet(),
                )
            }
            return VideoSettings(settings, rules)
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    }
}
