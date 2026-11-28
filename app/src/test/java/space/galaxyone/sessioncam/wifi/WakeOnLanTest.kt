package space.galaxyone.sessioncam.wifi

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class WakeOnLanTest {
    private val mac = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0x01, 0x02, 0x03)

    @Test
    fun packetIsSixFfThenTheMacSixteenTimes() {
        val packet = WakeOnLan.magicPacket("AABBCC010203")
        assertEquals(102, packet.size)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, packet.copyOfRange(0, 6))
        for (i in 0 until 16) assertArrayEquals(mac, packet.copyOfRange(6 + i * 6, 12 + i * 6))
    }

    @Test
    fun acceptsSeparators() {
        assertArrayEquals(WakeOnLan.magicPacket("AABBCC010203"), WakeOnLan.magicPacket("aa:bb:cc:01:02:03"))
        assertArrayEquals(WakeOnLan.magicPacket("AABBCC010203"), WakeOnLan.magicPacket("AA-BB-CC-01-02-03"))
    }

    @Test
    fun rejectsBadAddresses() {
        for (bad in listOf("", "AABBCC", "GGBBCC010203", "AABBCC01020304")) {
            assertThrows(IllegalArgumentException::class.java) { WakeOnLan.magicPacket(bad) }
        }
    }

    @Test
    fun nothingIsSentWithoutTheCameraNetwork() = runTest {
        try {
            WakeOnLan.send("AABBCC010203", null)
            fail("The packet should not have been sent")
        } catch (e: IOException) {
            assertEquals("Not connected to the camera", e.message)
        }
    }
}
