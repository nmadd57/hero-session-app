package space.galaxyone.sessioncam.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import space.galaxyone.sessioncam.stream.PreviewRelay

/**
 * Decodes a single frame from the camera's live preview without any on-screen view, for
 * Android Auto, which gives IOT-category car apps no video surface to render into.
 *
 * Experimental: this renders libVLC's output into an ImageReader instead of a real
 * SurfaceView, which isn't how the phone app's own preview works and hasn't been
 * confirmed against a real camera.
 */
object FrameGrabber {
    private const val WIDTH = 432
    private const val HEIGHT = 240

    /** Null if no frame arrived in time. Callers are expected to already be receiving [PreviewRelay]. */
    suspend fun grabOneFrame(context: Context, timeoutMs: Long = 8_000): Bitmap? {
        val libVlc = LibVLC(context, arrayListOf("--network-caching=300"))
        val player = MediaPlayer(libVlc)
        val reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2)
        val frame = CompletableDeferred<Bitmap?>()

        reader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = image.planes[0]
                val rowStride = plane.rowStride
                val bitmap = Bitmap.createBitmap(rowStride / 4, image.height, Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(plane.buffer)
                val cropped = if (rowStride / 4 == WIDTH) bitmap else Bitmap.createBitmap(bitmap, 0, 0, WIDTH, HEIGHT)
                frame.complete(cropped)
            } catch (e: Exception) {
                frame.complete(null)
            } finally {
                image.close()
            }
        }, null)

        return try {
            val vout = player.vlcVout
            vout.setVideoSurface(reader.surface, null)
            vout.setWindowSize(WIDTH, HEIGHT)
            vout.attachViews()
            val media = Media(libVlc, Uri.parse("udp://@127.0.0.1:${PreviewRelay.PLAYER_PORT}")).apply {
                setHWDecoderEnabled(false, false) // software decode: no view, so no GPU surface to decode into
                addOption(":network-caching=300")
                addOption(":demux=ts")
            }
            player.setMedia(media)
            media.release()
            player.play()
            withTimeoutOrNull(timeoutMs) { frame.await() }
        } finally {
            player.stop()
            player.vlcVout.detachViews()
            player.release()
            libVlc.release()
            reader.close()
        }
    }
}
