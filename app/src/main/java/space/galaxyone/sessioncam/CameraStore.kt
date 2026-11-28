package space.galaxyone.sessioncam

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A camera the app has connected to. */
data class SavedCamera(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val bleAddress: String = "",
    val ssid: String = "",
    val password: String = "",
    val mac: String = "",
    /** Whether the Wi-Fi password has already been replaced with one of our own. */
    val passwordChanged: Boolean = false,
    /** Other passwords that might still work, e.g. while a change hasn't been confirmed. */
    val fallbackPasswords: List<String> = emptyList(),
)

/** The saved cameras, kept in the app's private preferences (which aren't backed up). */
class CameraStore(private val prefs: SharedPreferences) {

    private val _cameras = MutableStateFlow(load())
    val cameras: StateFlow<List<SavedCamera>> = _cameras.asStateFlow()

    /** The camera used most recently. */
    var lastId: String
        get() = prefs.getString("lastCamera", "") ?: ""
        set(value) = prefs.edit().putString("lastCamera", value).apply()

    fun get(id: String): SavedCamera? = _cameras.value.firstOrNull { it.id == id }

    /** Finds a saved camera by hardware address, else network name, else Bluetooth address. */
    fun find(mac: String, ssid: String, bleAddress: String): SavedCamera? {
        val all = _cameras.value
        // Two different known hardware addresses always mean two different cameras.
        fun sameDevice(c: SavedCamera) = mac.isBlank() || c.mac.isBlank() || c.mac.equals(mac, ignoreCase = true)
        return all.firstOrNull { mac.isNotBlank() && it.mac.equals(mac, ignoreCase = true) }
            ?: all.firstOrNull { ssid.isNotBlank() && it.ssid == ssid && sameDevice(it) }
            ?: all.firstOrNull { bleAddress.isNotBlank() && it.bleAddress == bleAddress && sameDevice(it) }
    }

    /** Adds the camera, or replaces the saved one with the same id. Written to disk before returning. */
    fun put(camera: SavedCamera) {
        val all = _cameras.value
        save(if (all.any { it.id == camera.id }) all.map { if (it.id == camera.id) camera else it } else all + camera)
    }

    fun remove(id: String) = save(_cameras.value.filterNot { it.id == id })

    private fun save(cameras: List<SavedCamera>) {
        val json = JSONArray()
        cameras.forEach { c ->
            json.put(
                JSONObject()
                    .put("id", c.id).put("name", c.name).put("ble", c.bleAddress).put("ssid", c.ssid)
                    .put("password", c.password).put("mac", c.mac).put("changed", c.passwordChanged)
                    .put("fallbacks", JSONArray(c.fallbackPasswords))
            )
        }
        // commit(), not apply(): a new Wi-Fi password must be on disk before the camera gets it.
        prefs.edit().putString("cameras", json.toString()).commit()
        _cameras.value = cameras
    }

    private fun load(): List<SavedCamera> = runCatching {
        val json = JSONArray(prefs.getString("cameras", "[]"))
        (0 until json.length()).map { i ->
            val o = json.getJSONObject(i)
            val fallbacks = o.optJSONArray("fallbacks") ?: JSONArray()
            SavedCamera(
                o.getString("id"), o.getString("name"), o.optString("ble"), o.optString("ssid"),
                o.optString("password"), o.optString("mac"), o.optBoolean("changed"),
                (0 until fallbacks.length()).map { fallbacks.getString(it) },
            )
        }
    }.getOrDefault(emptyList())
}
