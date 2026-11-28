package space.galaxyone.sessioncam.api

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Network
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager

/**
 * HERO4-generation "gpControl" HTTP API (HERO4 Black/Silver/Session, HERO5 Session).
 * Reference: github.com/KonradIT/goprowifihack (HERO4 section).
 */
class GoProApi(private val networkProvider: () -> Network?) {

    companion object {
        const val HOST = "10.5.5.9"
        private const val BASE = "http://$HOST"
        private const val MEDIA = "http://$HOST:8080/videos/DCIM"
    }

    enum class Mode(val param: Int) { VIDEO(0), PHOTO(1), MULTISHOT(2) }

    data class MediaItem(val folder: String, val name: String, val sizeBytes: Long, val hasLowRes: Boolean) {
        val url get() = "$MEDIA/$folder/$name"
        /** The camera's small .LRV copy of a video when it has one, which streams more smoothly. */
        val previewUrl get() = if (isVideo && hasLowRes) "$MEDIA/$folder/${name.substringBeforeLast('.')}.LRV" else url
        val isVideo get() = name.endsWith(".MP4", ignoreCase = true)
        val thumbnailUrl get() = "$BASE/gp/gpMediaMetadata?p=$folder/$name"
    }

    /** Subset of /gp/gpControl/status for HERO4 cameras. */
    data class Status(val recording: Boolean, val batteryLevel: Int?, val videoSecondsLeft: Int?, val raw: JSONObject)

    // ---------- Commands ----------

    suspend fun shutter(on: Boolean) = get("/gp/gpControl/command/shutter?p=${if (on) 1 else 0}")
    suspend fun setMode(mode: Mode) = get("/gp/gpControl/command/mode?p=${mode.param}")
    suspend fun startPreviewStream() = get("/gp/gpControl/execute?p1=gpStream&a1=proto_v2&c1=restart")
    suspend fun stopPreviewStream() = get("/gp/gpControl/execute?p1=gpStream&c1=stop")
    suspend fun locate(on: Boolean) = get("/gp/gpControl/command/system/locate?p=${if (on) 1 else 0}")
    suspend fun sleep() = get("/gp/gpControl/command/system/sleep")

    /**
     * One-time pairing with the 4-digit PIN shown on the camera. The phone must
     * already be on the camera's Wi-Fi.
     */
    suspend fun pair(pin: String, deviceName: String) = withContext(Dispatchers.IO) {
        require(pin.length == 4 && pin.all { it.isDigit() }) { "The PIN is 4 digits" }
        for (step in listOf("start", "finish")) {
            getPairing("/gpPair?c=$step&pin=$pin&mode=0")
        }
        // Tells the camera the app is done, so it can leave the pairing screen. Best effort.
        val name = URLEncoder.encode(deviceName, "UTF-8")
        runCatching { get("/gp/gpControl/command/wireless/pair/complete?success=1&deviceName=$name") }
    }

    suspend fun info(): JSONObject = JSONObject(get("/gp/gpControl/info"))

    suspend fun status(): Status {
        val json = JSONObject(get("/gp/gpControl/status"))
        val s = json.optJSONObject("status") ?: JSONObject()
        return Status(
            recording = s.optInt("8", 0) == 1,              // 8 = system busy / recording
            batteryLevel = s.optInt("2", -1).takeIf { it >= 0 }, // 0-3, 4 = charging
            videoSecondsLeft = s.optInt("35", -1).takeIf { it >= 0 },
            raw = json,
        )
    }

    suspend fun mediaList(): List<MediaItem> {
        val json = JSONObject(get("/gp/gpMediaList"))
        val out = mutableListOf<MediaItem>()
        val media = json.optJSONArray("media") ?: return out
        for (i in 0 until media.length()) {
            val dir = media.getJSONObject(i)
            val folder = dir.getString("d")
            val files = dir.optJSONArray("fs") ?: continue
            for (j in 0 until files.length()) {
                val f = files.getJSONObject(j)
                out += MediaItem(
                    folder, f.getString("n"), f.optString("s", "0").toLongOrNull() ?: 0L,
                    hasLowRes = (f.optString("ls", "-1").toLongOrNull() ?: -1L) > 0, // ls = .LRV size
                )
            }
        }
        return out.sortedByDescending { it.name }
    }

    suspend fun thumbnail(item: MediaItem): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            open(item.thumbnailUrl).run {
                try { BitmapFactory.decodeStream(inputStream) } finally { disconnect() }
            }
        }.getOrNull()
    }

    /** Saves to Movies/SessionCam or Pictures/SessionCam so it shows up in the gallery. */
    suspend fun download(context: Context, item: MediaItem, onProgress: (Float) -> Unit) =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val collection = if (item.isVideo)
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
                put(MediaStore.MediaColumns.MIME_TYPE, if (item.isVideo) "video/mp4" else "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, if (item.isVideo) "Movies/SessionCam" else "Pictures/SessionCam")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: throw IOException("Couldn't create file")
            try {
                val conn = open(item.url)
                try {
                    val total = conn.contentLengthLong.takeIf { it > 0 } ?: item.sizeBytes
                    resolver.openOutputStream(uri)!!.use { out ->
                        conn.inputStream.use { input ->
                            val buf = ByteArray(256 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) onProgress(done.toFloat() / total)
                            }
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        }

    // ---------- Plumbing ----------

    private suspend fun get(path: String): String = withContext(Dispatchers.IO) {
        val conn = open(BASE + path)
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code for $path")
            body
        } finally {
            conn.disconnect()
        }
    }

    /**
     * GET over the camera's HTTPS port, used only for /gpPair. The camera needs an old TLS
     * version and has a certificate Android can't verify, so this builds its own socket:
     * both allowances apply to this one connection to the camera's address.
     * HttpsURLConnection isn't used because it picks the protocol versions itself.
     */
    private fun getPairing(path: String) {
        val trustCamera = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustCamera), SecureRandom()) }
        val plain = networkProvider()?.socketFactory?.createSocket() ?: Socket()
        plain.use {
            plain.connect(InetSocketAddress(HOST, 443), 5_000)
            plain.soTimeout = 15_000
            (tls.socketFactory.createSocket(plain, HOST, 443, true) as SSLSocket).use { socket ->
                socket.enabledProtocols = socket.supportedProtocols
                    .filter { it in setOf("TLSv1", "TLSv1.1", "TLSv1.2") }.toTypedArray()
                socket.startHandshake()
                socket.outputStream.write(
                    "GET $path HTTP/1.1\r\nHost: $HOST\r\nConnection: close\r\n\r\n".toByteArray()
                )
                socket.outputStream.flush()
                val statusLine = socket.inputStream.bufferedReader().readLine()
                    ?: throw IOException("No reply to pairing request")
                if (statusLine.split(" ").getOrNull(1)?.startsWith("2") != true)
                    throw IOException("Camera replied \"$statusLine\" to pairing request")
            }
        }
    }

    private fun open(url: String): HttpURLConnection {
        val u = URL(url)
        // Use the camera network explicitly, even if process binding hasn't happened.
        val conn = (networkProvider()?.openConnection(u) ?: u.openConnection()) as HttpURLConnection
        conn.connectTimeout = 5_000
        conn.readTimeout = 15_000
        return conn
    }
}
