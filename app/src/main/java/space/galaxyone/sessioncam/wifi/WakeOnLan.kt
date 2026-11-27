package space.galaxyone.sessioncam.wifi

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import space.galaxyone.sessioncam.api.GoProApi
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * HERO4 cameras keep their access point up briefly after being switched off and
 * power back on when they receive a Wake-on-LAN magic packet. The MAC comes from
 * /gp/gpControl/info ("ap_mac"), saved the first time the app talks to the camera.
 */
object WakeOnLan {
    suspend fun send(mac: String, network: Network?) = withContext(Dispatchers.IO) {
        val hex = mac.replace(":", "").replace("-", "")
        require(hex.length == 12) { "Bad MAC: $mac" }
        val macBytes = ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val packet = ByteArray(6 + 16 * 6)
        for (i in 0 until 6) packet[i] = 0xFF.toByte()
        for (rep in 0 until 16) macBytes.copyInto(packet, 6 + rep * 6)

        DatagramSocket().use { socket ->
            network?.bindSocket(socket)
            socket.broadcast = true
            val target = InetAddress.getByName(GoProApi.HOST)
            repeat(3) { socket.send(DatagramPacket(packet, packet.size, target, 9)) }
        }
    }
}
