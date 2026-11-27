package space.galaxyone.sessioncam.stream

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import space.galaxyone.sessioncam.api.GoProApi
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * HERO4-era cameras stop the UDP preview stream after a few seconds unless they
 * keep receiving this packet on port 8554. Run it for as long as the preview is open.
 */
object PreviewKeepAlive {
    const val STREAM_PORT = 8554
    private val PAYLOAD = "_GPHD_:0:0:2:0.000000\n".toByteArray()

    suspend fun run(network: Network?) = withContext(Dispatchers.IO) {
        DatagramSocket().use { socket ->
            network?.bindSocket(socket)
            val packet = DatagramPacket(PAYLOAD, PAYLOAD.size, InetAddress.getByName(GoProApi.HOST), STREAM_PORT)
            while (isActive) {
                runCatching { socket.send(packet) }
                delay(2_000)
            }
        }
    }
}
