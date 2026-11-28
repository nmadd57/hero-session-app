package space.galaxyone.sessioncam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraStoreTest {
    private val prefs = FakePreferences()
    private val first = SavedCamera(
        id = "1", name = "Helmet", bleAddress = "11:11:11:11:11:11", ssid = "GPTEST0001",
        password = "password-1", mac = "AABBCCDDEE01", passwordChanged = true, fallbackPasswords = listOf("older-pass"),
    )
    private val second = first.copy(id = "2", name = "Bike", bleAddress = "22:22:22:22:22:22", ssid = "GPTEST0002", mac = "AABBCCDDEE02")

    @Test
    fun camerasSurviveAReload() {
        CameraStore(prefs).apply { put(first); put(second) }
        assertEquals(listOf(first, second), CameraStore(prefs).cameras.value)
    }

    @Test
    fun savingIsWrittenToDiskBeforeReturning() {
        CameraStore(prefs).put(first)
        assertEquals(1, prefs.commits)
    }

    @Test
    fun putReplacesTheCameraWithTheSameId() {
        val store = CameraStore(prefs)
        store.put(first)
        store.put(first.copy(name = "Renamed"))
        assertEquals(listOf("Renamed"), store.cameras.value.map { it.name })
    }

    @Test
    fun removeDeletesOnlyThatCamera() {
        val store = CameraStore(prefs).apply { put(first); put(second) }
        store.remove("1")
        assertEquals(listOf(second), CameraStore(prefs).cameras.value)
    }

    @Test
    fun findsByMacThenNetworkNameThenBluetoothAddress() {
        val store = CameraStore(prefs).apply { put(first); put(second) }
        assertEquals("2", store.find("aabbccddee02", "GPTEST0001", "")?.id)
        assertEquals("2", store.find("", "GPTEST0002", "")?.id)
        assertEquals("1", store.find("", "unknown", "11:11:11:11:11:11")?.id)
    }

    @Test
    fun aDifferentMacIsNeverTheSameCamera() {
        val store = CameraStore(prefs).apply { put(first) }
        assertNull(store.find("FFFFFFFFFFFF", first.ssid, first.bleAddress))
    }

    @Test
    fun unreadableDataLoadsAsEmpty() {
        prefs.values["cameras"] = "not json"
        assertTrue(CameraStore(prefs).cameras.value.isEmpty())
    }
}
