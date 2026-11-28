package space.galaxyone.sessioncam.api

import org.json.JSONArray
import org.json.JSONObject

/**
 * The settings the connected camera offers, read from its own /gp/gpControl description,
 * so names, values and allowed combinations match its firmware.
 */
class CameraSchema(private val sections: Map<String, List<Setting>>, private val rules: List<Rule>) {

    data class Option(val value: Int, val label: String)
    data class Setting(val id: Int, val name: String, val options: List<Option>)

    /** While every condition (setting id → value) holds, [blocked] values of [settingId] aren't available. */
    data class Rule(val conditions: Map<Int, Int>, val settingId: Int, val blocked: Set<Int>)

    /** The settings with these [ids] in a section ("video", "photo", "multi_shot" or "setup"), in that order. */
    fun settings(section: String, ids: List<Int>): List<Setting> =
        ids.mapNotNull { id -> sections[section]?.firstOrNull { it.id == id } }

    /** All of a capture section's settings, without the sub mode ones that the mode picker covers. */
    fun captureSettings(section: String): List<Setting> =
        sections[section].orEmpty().filterNot { it.id in SUB_MODE_SETTINGS }

    /** The options of [setting] that are valid with the camera's [current] values. */
    fun allowed(setting: Setting, current: Map<Int, Int>): List<Option> {
        val active = rules.filter { rule ->
            rule.settingId == setting.id && rule.conditions.all { (id, value) -> current[id] == value }
        }
        return setting.options.filter { option -> active.none { option.value in it.blocked } }
    }

    companion object {
        /** Default and current sub mode of video, photo and multi-shot. */
        private val SUB_MODE_SETTINGS = setOf(1, 68, 16, 69, 27, 70)

        fun parse(json: JSONObject): CameraSchema {
            val sections = json.getJSONArray("modes").objects().associate { mode ->
                mode.getString("path_segment") to mode.getJSONArray("settings").objects().map { s ->
                    Setting(
                        s.getInt("id"),
                        s.getString("display_name"),
                        s.getJSONArray("options").objects().map { Option(it.getInt("value"), it.getString("display_name")) },
                    )
                }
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
            return CameraSchema(sections, rules)
        }

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
    }
}
