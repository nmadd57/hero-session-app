package space.galaxyone.sessioncam

import android.content.SharedPreferences

/** In-memory preferences that count how writes were made. Only strings are used by the app. */
class FakePreferences : SharedPreferences {
    val values = mutableMapOf<String, String?>()
    var commits = 0

    override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, String?>()
        override fun putString(key: String, value: String?) = apply { pending[key] = value }
        override fun commit(): Boolean {
            values.putAll(pending)
            commits++
            return true
        }
        override fun apply() {
            values.putAll(pending)
        }
        override fun putStringSet(key: String, values: MutableSet<String>?) = unused()
        override fun putInt(key: String, value: Int) = unused()
        override fun putLong(key: String, value: Long) = unused()
        override fun putFloat(key: String, value: Float) = unused()
        override fun putBoolean(key: String, value: Boolean) = unused()
        override fun remove(key: String) = apply { pending[key] = null }
        override fun clear() = unused()
    }

    override fun getAll(): MutableMap<String, *> = values
    override fun getStringSet(key: String, defValues: MutableSet<String>?) = unused()
    override fun getInt(key: String, defValue: Int) = unused()
    override fun getLong(key: String, defValue: Long) = unused()
    override fun getFloat(key: String, defValue: Float) = unused()
    override fun getBoolean(key: String, defValue: Boolean) = unused()
    override fun contains(key: String) = key in values
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    private fun unused(): Nothing = throw UnsupportedOperationException("not used by the app")
}
