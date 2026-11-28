package space.galaxyone.sessioncam.wifi

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.galaxyone.sessioncam.api.GoProApi
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * HERO4 cameras keep their access point up briefly after being switched off and
 * power back on when they receive a Wake-on-LAN magic packet. The MAC comes from
 * /gp/gpControl/info ("ap_mac"), saved the first time the app talks to the camera.
 */
object WakeOnLan {
    /** Six 0xFF bytes followed by the MAC sixteen times. */
    internal fun magicPacket(mac: String): ByteArray {
        val hex = mac.replace(":", "").replace("-", "")
        require(hex.length == 12 && hex.all { it.digitToIntOrNull(16) != null }) { "Bad MAC: $mac" }
        val macBytes = ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (rep in 0 until 16) macBytes.copyInto(packet, 6 + rep * 6)
        return packet
    }

    /** Sends on the camera's network only, and fails when there isn't one. */
    suspend fun send(mac: String, network: Network?) = withContext(Dispatchers.IO) {
        val camera = network ?: throw IOException("Not connected to the camera")
        val packet = magicPacket(mac)
        DatagramSocket().use { socket ->
            camera.bindSocket(socket)
            socket.broadcast = true
            val target = InetAddress.getByName(GoProApi.HOST)
            repeat(3) { socket.send(DatagramPacket(packet, packet.size, target, 9)) }
        }
    }
}
