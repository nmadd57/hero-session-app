package space.galaxyone.sessioncam.api

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class GoProApiTest {
    /** An API whose camera network has gone away. */
    private val offline = GoProApi { null }

    private suspend fun assertRefused(request: suspend () -> Unit) {
        try {
            request()
            fail("The request should have been refused")
        } catch (e: IOException) {
            assertEquals("Not connected to the camera", e.message)
        }
    }

    @Test
    fun nothingIsSentWithoutTheCameraNetwork() = runTest {
        assertRefused { offline.status() }
        assertRefused { offline.shutter(true) }
        assertRefused { offline.setWifi("GPTEST0001", "newpass22") }
        assertRefused { offline.pair("1234", "phone") }
    }

    @Test
    fun wifiNamesAndPasswordsAreChecked() {
        assertTrue(GoProApi.isValidWifiName("My_Camera-1@"))
        assertFalse(GoProApi.isValidWifiName("short"))
        assertFalse(GoProApi.isValidWifiName("has space here"))
        assertFalse(GoProApi.isValidWifiPassword("goprohero"))
        assertFalse(GoProApi.isValidWifiPassword("amp&ersand1"))
        assertFalse(GoProApi.isValidWifiPassword("a".repeat(33)))
        assertTrue(GoProApi.isValidWifiPassword("abcd2345efgh"))
    }

    @Test
    fun mediaListIsParsedNewestFirst() {
        val items = GoProApi.parseMediaList(
            JSONObject(
                """{"media":[{"d":"100GOPRO","fs":[
                    {"n":"GOPR0001.MP4","s":"1000","ls":"100"},
                    {"n":"GOPR0002.JPG","s":"50"},
                    {"n":"GOPR0003.MP4","s":"junk","ls":"-1"}]},
                  {"d":"101GOPRO"}]}"""
            )
        )
        assertEquals(listOf("GOPR0003.MP4", "GOPR0002.JPG", "GOPR0001.MP4"), items.map { it.name })
        assertEquals(0L, items[0].sizeBytes)
        assertEquals(items[0].url, items[0].previewUrl)
        assertTrue(items[2].previewUrl.endsWith("/100GOPRO/GOPR0001.LRV"))
        assertFalse(items[1].isVideo)
    }

    @Test
    fun emptyMediaListIsEmpty() {
        assertTrue(GoProApi.parseMediaList(JSONObject("{}")).isEmpty())
    }
}
