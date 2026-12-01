package space.galaxyone.sessioncam.api

import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.time.LocalDateTime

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

    @Test
    fun mediaTimesAreReadAsCameraWallClockAndPrefixDownloads() {
        val items = GoProApi.parseMediaList(
            JSONObject(
                """{"media":[{"d":"100GOPRO","fs":[
                    {"n":"GOPR0004.JPG","cre":"1796072712","mod":"1796072800"},
                    {"n":"GOPR0003.JPG","mod":"1796072712"},
                    {"n":"GOPR0002.JPG","mod":"junk"},
                    {"n":"GOPR0001.JPG"}]}]}"""
            )
        )
        val taken = LocalDateTime.of(2026, 11, 30, 21, 5, 12)
        assertEquals(listOf(taken, taken, null, null), items.map { it.takenAt })
        assertEquals("2026-11-30_21-05-12_GOPR0004.JPG", items[0].downloadName)
        assertEquals("GOPR0001.JPG", items[3].downloadName)
    }

    @Test
    fun networkScanIsParsedStrongestFirstWithoutDuplicates() {
        val scan = GoProApi.parseNetworkScan(
            JSONObject(
                """{"scan_id":3,"total":4,"index":0,"index_count":4,"ssid_array":[
                    {"ssid":"far","auth_type":1,"bars":0},
                    {"ssid":"home","auth_type":1,"bars":1},
                    {"ssid":"home","auth_type":1,"bars":3},
                    {"ssid":"","auth_type":0,"bars":4},
                    {"ssid":"cafe","auth_type":0,"bars":2}]}"""
            )
        )
        assertEquals(3, scan.id)
        assertEquals(listOf("home", "cafe", "far"), scan.networks.map { it.ssid })
        assertTrue(scan.networks[1].isOpen)
        assertFalse(scan.networks[0].isOpen)
    }

    @Test
    fun emptyNetworkScanIsEmpty() {
        val scan = GoProApi.parseNetworkScan(JSONObject("""{"scan_id":0,"total":0,"ssid_array":[]}"""))
        assertTrue(scan.networks.isEmpty())
    }

    @Test
    fun networkDetailsAreEncodedIntoTheRequest() {
        val path = GoProApi.networkPath("select", GoProApi.WifiNetwork("My Home & Co", 1, 2), "p+ss word#1")
        assertEquals(
            "/gp/gpControl/command/wireless/ssid/select?ssid=My%20Home%20%26%20Co&auth_type=1&pw=p%2Bss%20word%231",
            path,
        )
    }

    @Test
    fun joiningIsRefusedWithoutTheCameraNetworkAndKeepsThePasswordOutOfTheError() = runTest {
        try {
            offline.selectNetwork(GoProApi.WifiNetwork("home", 1, 2), "secretpass1")
            fail("The request should have been refused")
        } catch (e: IOException) {
            assertFalse(e.message.orEmpty().contains("secretpass1"))
        }
        assertRefused { offline.startNetworkScan() }
    }
}
