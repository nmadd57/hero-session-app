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
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

/**
 * HERO4-generation "gpControl" HTTP API (HERO4 Black/Silver/Session, HERO5 Session).
 * Reference: github.com/KonradIT/goprowifihack (HERO4 section).
 */
class GoProApi(private val networkProvider: () -> Network?) {

    companion object {
        const val HOST = "10.5.5.9"
        private const val BASE = "http://$HOST"
        private const val MEDIA = "http://$HOST:8080/videos/DCIM"

        private val FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.US)

        /** Reads /gp/gpMediaList: folders ("d") of files ("fs"), newest name first. */
        internal fun parseMediaList(json: JSONObject): List<MediaItem> {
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
                        takenAt = cameraTime(f.optString("cre")) ?: cameraTime(f.optString("mod")),
                    )
                }
            }
            return out.sortedByDescending { it.name }
        }

        /**
         * A file time from the media list, in seconds since 1970. The camera's clock has no time
         * zone, so the seconds count its own wall-clock time and are read back as UTC.
         */
        private fun cameraTime(seconds: String): LocalDateTime? =
            seconds.toLongOrNull()?.takeIf { it in 1..0xFFFF_FFFFL }
                ?.let { LocalDateTime.ofEpochSecond(it, 0, ZoneOffset.UTC) }

        /** Reads the result of the camera's own Wi-Fi scan, strongest first. */
        internal fun parseNetworkScan(json: JSONObject): NetworkScan {
            val array = json.optJSONArray("ssid_array")
            val networks = (0 until (array?.length() ?: 0)).map { i ->
                val n = array!!.getJSONObject(i)
                WifiNetwork(n.getString("ssid"), n.optInt("auth_type"), n.optInt("bars"))
            }
            return NetworkScan(
                json.optInt("scan_id"),
                networks.filter { it.ssid.isNotBlank() }.sortedByDescending { it.bars }.distinctBy { it.ssid },
            )
        }

        /** The request that saves or selects (joins) a network. It contains the password. */
        internal fun networkPath(command: String, network: WifiNetwork, password: String): String {
            // The camera is given %20 for a space, as "+" may be taken literally.
            fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
            return "/gp/gpControl/command/wireless/ssid/$command" +
                "?ssid=${encode(network.ssid)}&auth_type=${network.authType}&pw=${encode(password)}"
        }

        private val WIFI_TEXT = Regex("[A-Za-z0-9_@-]{8,32}")
        fun isValidWifiName(name: String) = WIFI_TEXT.matches(name)
        fun isValidWifiPassword(password: String) = WIFI_TEXT.matches(password) && password != "goprohero"
    }

    /** [takenAt] is the camera clock's time for the file, or null if the camera didn't report one. */
    data class MediaItem(
        val folder: String,
        val name: String,
        val sizeBytes: Long,
        val hasLowRes: Boolean,
        val takenAt: LocalDateTime? = null,
    ) {
        /** The name a download is saved under: the camera's, after the date and time when known. */
        val downloadName get() = takenAt?.let { "${FILE_TIME.format(it)}_$name" } ?: name
        val url get() = "$MEDIA/$folder/$name"
        /** The camera's small .LRV copy of a video when it has one, which streams more smoothly. */
        val previewUrl get() = if (isVideo && hasLowRes) "$MEDIA/$folder/${name.substringBeforeLast('.')}.LRV" else url
        val isVideo get() = name.endsWith(".MP4", ignoreCase = true)
        val thumbnailUrl get() = "$BASE/gp/gpMediaMetadata?p=$folder/$name"
    }

    /** A network the camera can see. [authType] is the camera's own code; 0 is an open network. */
    data class WifiNetwork(val ssid: String, val authType: Int, val bars: Int) {
        val isOpen get() = authType == 0
    }

    data class NetworkScan(val id: Int, val networks: List<WifiNetwork>)

    /** Subset of /gp/gpControl/status for HERO4 cameras. */
    data class Status(val recording: Boolean, val batteryLevel: Int?, val videoSecondsLeft: Int?, val raw: JSONObject) {
        /** Current camera mode: 0 video, 1 photo, 2 multi-shot. */
        val mode: Int?
            get() = raw.optJSONObject("status")?.optInt("43", -1)?.takeIf { it >= 0 }

        /** Current value of each camera setting, by setting id. */
        val settings: Map<Int, Int>
            get() {
                val json = raw.optJSONObject("settings") ?: return emptyMap()
                return json.keys().asSequence()
                    .mapNotNull { key -> key.toIntOrNull()?.let { it to json.optInt(key) } }
                    .toMap()
            }
    }

    // ---------- Commands ----------

    suspend fun shutter(on: Boolean) = get("/gp/gpControl/command/shutter?p=${if (on) 1 else 0}")
    suspend fun setCaptureMode(mode: CaptureMode) =
        get("/gp/gpControl/command/sub_mode?mode=${mode.mode}&sub_mode=${mode.subMode}")
    suspend fun startPreviewStream() = get("/gp/gpControl/execute?p1=gpStream&a1=proto_v2&c1=restart")
    suspend fun stopPreviewStream() = get("/gp/gpControl/execute?p1=gpStream&c1=stop")
    suspend fun locate(on: Boolean) = get("/gp/gpControl/command/system/locate?p=${if (on) 1 else 0}")
    suspend fun sleep() = get("/gp/gpControl/command/system/sleep")
    /** A real power-off, unlike [sleep]'s low-power standby. Undocumented. */
    suspend fun shutdown() = get("/gp/gpControl/command/system/shutdown")
    /** Erases camera settings and the Wi-Fi name/password back to defaults. Not photos/videos. Undocumented. */
    suspend fun factoryReset() = get("/gp/gpControl/command/system/factory_reset")
    /** Deletes every photo and video on the SD card. Undocumented. */
    suspend fun deleteAll() = get("/gp/gpControl/command/storage/delete/all")
    suspend fun tagMoment() = get("/gp/gpControl/command/storage/tag_moment")
    suspend fun tagMomentPlayback() = get("/gp/gpControl/command/storage/tag_moment/playback")

    /** Sends an arbitrary path to the camera and returns the raw response, for the debug console. */
    suspend fun rawRequest(path: String): String = get(path)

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

    suspend fun schema(): CameraSchema = CameraSchema.parse(JSONObject(get("/gp/gpControl")))

    suspend fun changeSetting(id: Int, value: Int) = get("/gp/gpControl/setting/$id/$value")

    /** The camera takes year (two digits), month, day, hour, minute and second as one byte each. */
    suspend fun setClock(time: Calendar) {
        val fields = listOf(
            time[Calendar.YEAR] % 100, time[Calendar.MONTH] + 1, time[Calendar.DAY_OF_MONTH],
            time[Calendar.HOUR_OF_DAY], time[Calendar.MINUTE], time[Calendar.SECOND],
        )
        get("/gp/gpControl/command/setup/date_time?p=" + fields.joinToString("") { "%%%02x".format(it) })
    }

    /**
     * Copies this phone's date and time to the camera, unless it's recording. Returns whether
     * the clock was set.
     */
    suspend fun syncClockIfIdle(): Boolean {
        if (status().recording) return false
        setClock(Calendar.getInstance())
        return true
    }

    suspend fun setWifi(name: String, password: String) {
        require(isValidWifiName(name) && isValidWifiPassword(password)) { "Name or password not allowed" }
        // The error for a failed request must not include the password.
        get("/gp/gpControl/command/wireless/ap/ssid?ssid=$name&pw=$password", label = "Wi-Fi change")
    }

    // ---------- Joining another network ----------

    /** Asks the camera to look for networks. Returns the scan's id, to match against [networkScan]. */
    suspend fun startNetworkScan(): Int =
        JSONObject(get("/gp/gpControl/command/wireless/ssid/scan?p=1")).optInt("scan_id")

    suspend fun networkScan(): NetworkScan =
        parseNetworkScan(JSONObject(get("/gp/gpControl/command/wireless/ssid/list")))

    suspend fun saveNetwork(network: WifiNetwork, password: String) =
        sendNetwork("save", network, password)

    suspend fun selectNetwork(network: WifiNetwork, password: String) =
        sendNetwork("select", network, password)

    private suspend fun sendNetwork(command: String, network: WifiNetwork, password: String) {
        try {
            get(networkPath(command, network, password), label = "network $command")
        } catch (e: IOException) {
            // Some errors quote the address, which holds the password.
            val reason = e.message?.takeIf { it.startsWith("HTTP ") } ?: "no reply from the camera"
            throw IOException(reason)
        }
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

    suspend fun mediaList(): List<MediaItem> = parseMediaList(JSONObject(get("/gp/gpMediaList")))

    /** Deletes a single file from the SD card. There's no undo. */
    suspend fun delete(item: MediaItem) = get("/gp/gpControl/command/storage/delete?p=${item.folder}/${item.name}")

    /** Raw EXIF (photos) or video-info (videos) JSON from the camera, for the metadata viewer. */
    suspend fun metadata(item: MediaItem): String =
        get("/gp/gpMediaMetadata?p=${item.folder}/${item.name}&t=${if (item.isVideo) "videoinfo" else "exif"}")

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
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.downloadName)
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

    /**
     * Names of files this app has already saved, from both download folders. Android lets an app
     * list the media it saved itself without any storage permission.
     */
    suspend fun downloadedNames(context: Context): Set<String> = withContext(Dispatchers.IO) {
        val names = mutableSetOf<String>()
        val folders = listOf(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Movies/SessionCam/",
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to "Pictures/SessionCam/",
        )
        for ((collection, folder) in folders) {
            runCatching {
                context.contentResolver.query(
                    collection, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(folder), null,
                )?.use { c -> while (c.moveToNext()) names += c.getString(0) }
            }
        }
        names
    }

    // ---------- Plumbing ----------

    private suspend fun get(path: String, label: String = path): String = withContext(Dispatchers.IO) {
        val conn = open(BASE + path)
        try {
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IOException("HTTP $code for $label")
            body
        } finally {
            conn.disconnect()
        }
    }

    /** GET over the camera's HTTPS port, used only for /gpPair. See [CameraTls]. */
    private fun getPairing(path: String) {
        cameraNetwork().socketFactory.createSocket().use { socket ->
            socket.connect(InetSocketAddress(HOST, 443), 5_000)
            socket.soTimeout = 15_000
            val statusLine = CameraTls.get(socket, HOST, path)
            if (statusLine.split(" ").getOrNull(1)?.startsWith("2") != true)
                throw IOException("Camera replied \"$statusLine\" to pairing request")
        }
    }

    /**
     * The camera's network, or an error. There is deliberately no fallback: 10.5.5.9 is an ordinary
     * private address, and on another network it could be someone else's device, which would then
     * receive commands, the pairing PIN or a new Wi-Fi password.
     */
    private fun cameraNetwork(): Network = networkProvider() ?: throw IOException("Not connected to the camera")

    private fun open(url: String): HttpURLConnection {
        val conn = cameraNetwork().openConnection(URL(url)) as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 5_000
        conn.readTimeout = 15_000
        return conn
    }
}
