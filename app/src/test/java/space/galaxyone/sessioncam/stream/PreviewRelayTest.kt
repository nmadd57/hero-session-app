package space.galaxyone.sessioncam.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewRelayTest {
    /** [header] arbitrary bytes followed by [packets] MPEG-TS packets, each starting with the sync byte. */
    private fun datagram(header: Int, packets: Int) = ByteArray(header + packets * 188).also { d ->
        for (i in 0 until packets) d[header + i * 188] = 0x47
    }

    private fun skip(d: ByteArray, length: Int = d.size) = PreviewRelay.headerLength(d, length)

    @Test
    fun stripsTheCameraHeader() {
        for (packets in 1..7) assertEquals(12, skip(datagram(12, packets)))
    }

    @Test
    fun leavesPlainStreamDataAlone() {
        assertEquals(0, skip(datagram(0, 7)))
    }

    @Test
    fun leavesUnexpectedDataAlone() {
        assertEquals(0, skip(datagram(12, 2).also { it[12] = 0 })) // no sync byte after the header
        assertEquals(0, skip(datagram(4, 2)))                      // some other header size
        assertEquals(0, skip(ByteArray(12)))                       // header only
    }

    @Test
    fun usesTheReceivedLengthNotTheBufferSize() {
        val buffer = datagram(12, 3).copyOf(65_535)
        assertEquals(12, skip(buffer, 12 + 3 * 188))
    }
}
