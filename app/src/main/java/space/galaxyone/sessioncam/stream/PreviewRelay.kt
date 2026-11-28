package space.galaxyone.sessioncam.stream

import android.net.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import space.galaxyone.sessioncam.api.GoProApi
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/**
 * Receives the camera's MPEG-TS preview on UDP 8554 and passes it to the player on
 * localhost, counting packets so the log shows whether the camera is sending anything.
 *
 * The HERO4 Session puts a 12-byte header in front of the TS packets in each datagram.
 * It's removed here, because the player expects plain MPEG-TS.
 *
 * It also sends the keep-alive HERO4-era cameras need, without which the stream stops
 * after a few seconds. Run it for as long as the preview is open.
 */
object PreviewRelay {
    private const val CAMERA_PORT = 8554
    const val PLAYER_PORT = 8555
    private const val CAMERA_HEADER_BYTES = 12
    private const val TS_PACKET_BYTES = 188
    private const val TS_SYNC: Byte = 0x47
    private const val KEEP_ALIVE_MS = 2_500L
    private val KEEP_ALIVE = "_GPHD_:0:0:2:0.000000\n".toByteArray()
    private val REPORT_AT_SECONDS = listOf(5, 15, 30)

    suspend fun run(network: Network?, onReport: (seconds: Int, packets: Long, bytes: Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val cameraNetwork = network ?: throw IOException("Not connected to the camera")
            DatagramSocket(null).use { camera ->
                camera.reuseAddress = true
                camera.bind(InetSocketAddress(CAMERA_PORT))
                cameraNetwork.bindSocket(camera)
                camera.soTimeout = 500
                DatagramSocket().use { player ->
                    val keepAlive = DatagramPacket(
                        KEEP_ALIVE, KEEP_ALIVE.size, InetAddress.getByName(GoProApi.HOST), CAMERA_PORT
                    )
                    val playerAddress = InetAddress.getByName("127.0.0.1")
                    val buffer = ByteArray(65_535)
                    val incoming = DatagramPacket(buffer, buffer.size)
                    val started = System.nanoTime()
                    var nextKeepAlive = 0L
                    var packets = 0L
                    var bytes = 0L
                    var reports = 0
                    while (isActive) {
                        val elapsed = (System.nanoTime() - started) / 1_000_000
                        if (elapsed >= nextKeepAlive) {
                            runCatching { camera.send(keepAlive) }
                            nextKeepAlive = elapsed + KEEP_ALIVE_MS
                        }
                        val due = REPORT_AT_SECONDS.getOrNull(reports)
                        if (due != null && elapsed >= due * 1_000) {
                            onReport(due, packets, bytes)
                            reports++
                        }
                        try {
                            incoming.length = buffer.size
                            camera.receive(incoming)
                        } catch (e: SocketTimeoutException) {
                            continue
                        }
                        packets++
                        bytes += incoming.length
                        val skip = headerLength(buffer, incoming.length)
                        runCatching {
                            player.send(DatagramPacket(buffer, skip, incoming.length - skip, playerAddress, PLAYER_PORT))
                        }
                    }
                }
            }
        }

    /** How many bytes precede the TS data: the camera's header if the datagram has one, else none. */
    internal fun headerLength(datagram: ByteArray, length: Int): Int =
        if (length > CAMERA_HEADER_BYTES && length % TS_PACKET_BYTES == CAMERA_HEADER_BYTES &&
            datagram[CAMERA_HEADER_BYTES] == TS_SYNC
        ) CAMERA_HEADER_BYTES else 0
}
