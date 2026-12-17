package space.galaxyone.sessioncam

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import space.galaxyone.sessioncam.api.GoProApi
import space.galaxyone.sessioncam.api.CameraSchema
import space.galaxyone.sessioncam.api.CaptureMode
import space.galaxyone.sessioncam.ble.GoProBle
import space.galaxyone.sessioncam.stream.PreviewRelay
import space.galaxyone.sessioncam.wifi.CameraWifi
import space.galaxyone.sessioncam.wifi.WakeOnLan
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val ATTEMPTS = 5
private const val LOG_LINES = 500
// Live preview stream: bit rate (62) and window size (64).
private val PREVIEW_STREAM_SETTINGS = setOf(62, 64)

class CameraViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("camera", Context.MODE_PRIVATE)

    private val logStore = LogStore(File(app.filesDir, "log.txt"), LOG_LINES)
    val log: StateFlow<List<String>> = logStore.lines

    fun log(line: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        logStore.add("$t  $line")
    }

    // Lines carry only the time, so each start records the date.
    init {
        log("App ${BuildConfig.VERSION_NAME} started, ${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}")
    }

    val ble = GoProBle(app) { log(it) }
    val wifi = CameraWifi(app) { log(it) }
    val api = GoProApi { wifi.network.value }

    // ---------- Saved cameras ----------

    private val store = CameraStore(prefs)
    val cameras: StateFlow<List<SavedCamera>> = store.cameras

    private val _activeId = MutableStateFlow<String?>(null)
    /** The saved camera currently connected over Wi-Fi. */
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    /** What the current connection was made with. */
    private data class Link(val ssid: String = "", val password: String = "", val bleAddress: String = "")

    private var link = Link()
    private var macAddress = ""
    val activeSsid get() = link.ssid
    val activeMac get() = macAddress

    fun rename(id: String, name: String) {
        val camera = store.get(id) ?: return
        if (name.isNotBlank()) store.put(camera.copy(name = name.trim()))
    }

    fun remove(id: String) {
        if (_activeId.value == id) disconnect()
        store.remove(id)
    }

    // ---------- Camera state ----------

    private val _status = MutableStateFlow<GoProApi.Status?>(null)
    val status: StateFlow<GoProApi.Status?> = _status.asStateFlow()

    private val _media = MutableStateFlow<List<GoProApi.MediaItem>>(emptyList())
    val media: StateFlow<List<GoProApi.MediaItem>> = _media.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads.asStateFlow()

    private var statusJob: Job? = null
    private var secureJob: Job? = null
    private var keepAliveJob: Job? = null

    private fun launchSafe(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { log("$label failed: ${e.message}") }
    }

    // ---------- Connecting ----------

    private val _autoConnect = MutableStateFlow(prefs.getString("auto", "on") == "on")
    val autoConnect: StateFlow<Boolean> = _autoConnect.asStateFlow()

    private val _connecting = MutableStateFlow(false)
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    private var connectJob: Job? = null
    private var launched = false

    fun setAutoConnect(on: Boolean) {
        prefs.edit().putString("auto", if (on) "on" else "off").apply()
        _autoConnect.value = on
    }

    /** Runs once, after the Bluetooth permission request has been answered. */
    fun onAppReady() {
        if (launched) return
        launched = true
        viewModelScope.launch { keepBatteryCurrent() }
        if (!_autoConnect.value) return
        val last = store.get(store.lastId) ?: cameras.value.firstOrNull()
        if (last != null) connect(last.id)
        // Nothing saved yet, but the phone may already be paired with a camera.
        else attempt("Connect") { ble.pairedCameras().firstOrNull()?.let { addDevice(it.address) } }
    }

    /** Starts one connection attempt, replacing whatever is connected now. */
    private fun attempt(label: String, block: suspend () -> Unit) {
        if (connectJob?.isActive == true || secureJob?.isActive == true) return
        connectJob = launchSafe(label) {
            _connecting.value = true
            try {
                disconnectWifi()
                block()
            } finally {
                _connecting.value = false
            }
        }
    }

    /** Connects to a saved camera: over Bluetooth first, then with the saved Wi-Fi details. */
    fun connect(id: String) = attempt("Connect") {
        val camera = store.get(id) ?: return@attempt
        macAddress = camera.mac
        ble.disconnect()
        if (joinSavedOverBluetooth(camera)) return@attempt
        if (camera.ssid.isBlank()) return@attempt
        ble.disconnect()
        for (password in camera.passwordsToTry()) {
            log("Trying the saved Wi-Fi details for ${camera.name}")
            if (join(Link(camera.ssid, password, camera.bleAddress))) break
        }
    }

    private suspend fun joinSavedOverBluetooth(camera: SavedCamera): Boolean {
        // The saved address is tried first; other paired cameras are checked by network name.
        val candidates = (listOfNotNull(ble.device(camera.bleAddress)) + ble.pairedCameras()).distinctBy { it.address }
        for (device in candidates) {
            if (!ble.connect(device)) continue
            val name = ble.readWifiText(GoProBle.WIFI_NAME)
            if (name != null && (camera.ssid.isBlank() || name == camera.ssid)) return joinWith(device.address, name)
            ble.disconnect()
        }
        log("Couldn't reach ${camera.name} over Bluetooth")
        return false
    }

    /** With a Bluetooth connection open: reads the password, turns Wi-Fi on and joins. */
    private suspend fun joinWith(bleAddress: String, ssid: String): Boolean {
        val password = ble.readWifiText(GoProBle.WIFI_PASSWORD)
        if (!ble.send(GoProBle.WIFI_AP_ON)) log("BLE: couldn't ask the camera to turn Wi-Fi on")
        if (password == null) return false
        log("BLE: camera network is $ssid")
        return join(Link(ssid, password, bleAddress))
    }

    /** Scans for a camera to add. With more than one in range, the user picks from the list. */
    fun addCamera() = attempt("Add camera") {
        ble.disconnect()
        ble.startScan()
        withTimeoutOrNull(20_000) { ble.found.first { it.isNotEmpty() } }
        delay(3_000) // give any other cameras a chance to appear
        ble.stopScan()
        val found = ble.found.value
        when (found.size) {
            0 -> log("No camera found over Bluetooth. Start app pairing on the camera and try again.")
            1 -> addDevice(found.single().address)
            else -> log("Several cameras found. Tap the one to add.")
        }
    }

    fun addFound(address: String) = attempt("Add camera") { addDevice(address) }

    private suspend fun addDevice(address: String) {
        val device = ble.device(address) ?: return
        macAddress = ""
        if (!ble.connect(device)) return
        val name = ble.readWifiText(GoProBle.WIFI_NAME)
        if (name == null || !joinWith(device.address, name)) {
            log("Couldn't finish adding the camera. If this keeps happening, forget it in Android's Bluetooth settings and try again.")
        }
    }

    fun connectManually(ssid: String, password: String, mac: String) = attempt("Connect") {
        ble.disconnect()
        macAddress = mac.trim().ifBlank { store.find("", ssid, "")?.mac.orEmpty() }
        join(Link(ssid, password))
    }

    private suspend fun join(target: Link): Boolean {
        disconnectWifi()
        link = target
        val result = wifi.connect(target.ssid, target.password)
        statusJob = viewModelScope.launch {
            // Wait for the network, then poll status every few seconds.
            wifi.network.collect { net ->
                if (net == null) return@collect
                if (onCameraReachable()) saveAndSecure()
                while (isActive && wifi.network.value != null) {
                    runCatching { _status.value = api.status() }
                    delay(3_000)
                }
            }
        }
        return withTimeoutOrNull(45_000) { result.await() } ?: false
    }

    fun disconnect() {
        connectJob?.cancel()
        secureJob?.cancel()
        disconnectWifi()
        ble.disconnect()
    }

    private fun disconnectWifi() {
        statusJob?.cancel()
        stopPreview()
        wifi.disconnect()
        _status.value = null
        _schema.value = null
        _activeId.value = null
    }

    /** Re-reads the battery, and reopens Bluetooth now and then if it drops while on Wi-Fi. */
    private suspend fun keepBatteryCurrent() {
        var tick = 0
        while (true) {
            delay(30_000)
            tick++
            if (connectJob?.isActive == true || secureJob?.isActive == true) continue
            runCatching {
                if (ble.isConnected) ble.readBattery()
                else if (tick % 4 == 0 && wifi.network.value != null) {
                    val device = ble.device(link.bleAddress)
                    if (device?.bondState == BluetoothDevice.BOND_BONDED && ble.connect(device) && ble.readWifiText(GoProBle.WIFI_NAME) != link.ssid) ble.disconnect()
                }
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    // ---------- Saving and securing ----------

    /** Called once the camera has answered over Wi-Fi. */
    private fun saveAndSecure() {
        val known = store.find(macAddress, link.ssid, link.bleAddress)
        val base = known ?: SavedCamera(name = link.ssid)
        val camera = base.connectedWith(link.ssid, link.password, macAddress, link.bleAddress)
        store.put(camera)
        store.lastId = camera.id
        _activeId.value = camera.id
        if (known == null) log("Saved ${camera.name}")
        if (!camera.passwordChanged) secure("Securing the camera") { replacePassword(camera) }
    }

    private val _securing = MutableStateFlow(false)
    /** Whether the Wi-Fi password is being replaced. */
    val securing: StateFlow<Boolean> = _securing.asStateFlow()

    private fun secure(label: String, block: suspend () -> Unit) {
        _securing.value = true
        secureJob = launchSafe(label) { block() }
            .also { job -> job.invokeOnCompletion { _securing.value = false } }
    }

    /** Gives the connected camera a new random Wi-Fi password, when asked from Settings. */
    fun rotatePassword() {
        if (connectJob?.isActive == true || secureJob?.isActive == true) return
        val camera = _activeId.value?.let { store.get(it) }
        if (camera == null) {
            log("Password change: connect to a saved camera first")
            return
        }
        secure("Password change") {
            if (!ble.isConnected || ble.readWifiText(GoProBle.WIFI_NAME) != camera.ssid) openBluetooth(camera)
            replacePassword(camera)
        }
    }

    /** Opens Bluetooth to the paired camera that has this camera's network name. */
    private suspend fun openBluetooth(camera: SavedCamera) {
        ble.disconnect()
        val candidates = (listOfNotNull(ble.device(camera.bleAddress)) + ble.pairedCameras()).distinctBy { it.address }
        for (device in candidates) {
            if (!ble.connect(device)) continue
            if (ble.readWifiText(GoProBle.WIFI_NAME) == camera.ssid) {
                link = link.copy(bleAddress = device.address)
                return
            }
            ble.disconnect()
        }
    }

    /**
     * Gives the camera a random Wi-Fi password. Only done with Bluetooth connected to the same
     * camera, because reading the password back is how the change is confirmed and recovered.
     */
    private suspend fun replacePassword(camera: SavedCamera) {
        if (!ble.isConnected || ble.readWifiText(GoProBle.WIFI_NAME) != camera.ssid) {
            log("The Wi-Fi password is unchanged. Replacing it needs Bluetooth: add this camera from the Connect tab first.")
            return
        }
        val old = camera.password
        val new = generateWifiPassword(SecureRandom())
        // Save both before sending, so neither can be lost if the connection drops.
        store.put(camera.withPendingPassword(new))
        try {
            api.setWifi(camera.ssid, new)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Password change request: ${e.message}")
        }
        delay(1_500)
        val reported = ble.readWifiText(GoProBle.WIFI_PASSWORD)
        if (reported != new) {
            log(
                if (reported == old) "The camera kept its old Wi-Fi password"
                else "Couldn't confirm the new Wi-Fi password; the app will try both"
            )
            return
        }
        val current = store.get(camera.id) ?: return
        store.put(current.changedTo(new))
        log("Wi-Fi password replaced. Reconnecting…")
        // Restart the camera's access point so the new password takes effect.
        disconnectWifi()
        ble.send(GoProBle.WIFI_AP_OFF)
        delay(2_000)
        ble.send(GoProBle.WIFI_AP_ON)
        delay(3_000)
        if (!join(Link(camera.ssid, new, link.bleAddress))) {
            log("The new password didn't connect yet; trying the old one")
            join(Link(camera.ssid, old, link.bleAddress))
        }
    }

    /**
     * The HERO4 Session can have its Wi-Fi up while ignoring requests until it gets a magic
     * packet, so send one before each attempt.
     */
    private suspend fun onCameraReachable(): Boolean {
        if (macAddress.isBlank()) log("No camera MAC saved yet; it will be read from the camera.")
        var failure: String? = null
        for (attempt in 1..ATTEMPTS) {
            if (macAddress.isNotBlank()) {
                runCatching { WakeOnLan.send(macAddress, wifi.network.value) }
                    .onFailure { log("Wake packet failed: ${it.message}") }
                delay(1_000)
            }
            try {
                val info = api.info().optJSONObject("info")
                info?.optString("ap_mac")?.takeIf { it.isNotBlank() }?.let { macAddress = it }
                log("Camera: ${info?.optString("model_name")}, firmware ${info?.optString("firmware_version")}")
                setClockOnConnect()
                return true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.message
                if (wifi.network.value == null) break
                log("No answer from camera (attempt $attempt of $ATTEMPTS)")
            }
        }
        log("Camera not answering on ${GoProApi.HOST}: $failure")
        return false
    }

    /** A failure is only logged, so it doesn't hold up the connection. */
    private suspend fun setClockOnConnect() {
        try {
            if (api.syncClockIfIdle()) log("Camera clock set")
            else log("Camera is recording, so its clock was left alone")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Set clock failed: ${e.message}")
        }
    }

    fun pair(pin: String) = launchSafe("Pairing") {
        api.pair(pin, Build.MODEL)
        log("Paired with camera")
        if (onCameraReachable() && _activeId.value == null) saveAndSecure()
    }

    fun wake() = launchSafe("Wake-on-LAN") {
        if (macAddress.isBlank()) {
            log("Wake-on-LAN: the camera's MAC isn't known yet. It can be entered under manual connection.")
            return@launchSafe
        }
        WakeOnLan.send(macAddress, wifi.network.value)
        log("Wake-on-LAN sent to $macAddress")
    }

    // ---------- Camera controls ----------

    fun shutter(on: Boolean) = launchSafe("Shutter") { api.shutter(on); log(if (on) "Recording" else "Stopped") }
    fun syncClock() = launchSafe("Set clock") { api.setClock(Calendar.getInstance()); log("Camera clock set") }

    fun changeWifi(name: String, newPassword: String) = launchSafe("Wi-Fi change") {
        val camera = _activeId.value?.let { store.get(it) }
        // Remember the new password before sending it, in case the reply never arrives.
        camera?.let { store.put(it.withPendingPassword(newPassword)) }
        api.setWifi(name, newPassword)
        camera?.let { store.put(it.changedTo(newPassword, name)) }
        disconnect()
        log("Wi-Fi details changed. Turn the camera's wireless off and on, then connect to $name.")
    }
    private val _locating = MutableStateFlow(false)
    val locating: StateFlow<Boolean> = _locating.asStateFlow()
    fun setLocate(on: Boolean) = launchSafe("Locate") { api.locate(on); _locating.value = on }

    fun sleepCamera() = launchSafe("Sleep") { api.sleep(); log("Camera sleeping") }
    fun shutdownCamera() = launchSafe("Shutdown") { api.shutdown(); log("Camera shutting down") }
    fun tagMoment() = launchSafe("Tag moment") { api.tagMoment(); log("Moment tagged") }
    fun tagMomentPlayback() = launchSafe("Tag moment") { api.tagMomentPlayback(); log("Moment tagged during playback") }

    fun factoryReset() = launchSafe("Factory reset") {
        api.factoryReset()
        log("Camera factory reset. Its Wi-Fi name and password have gone back to default.")
    }
    fun deleteAllMedia() = launchSafe("Delete all") {
        api.deleteAll()
        log("All photos and videos deleted from the camera's SD card.")
    }

    // ---------- Debug console ----------

    private val _debugResponse = MutableStateFlow("")
    val debugResponse: StateFlow<String> = _debugResponse.asStateFlow()

    fun sendDebugCommand(path: String) = launchSafe("Debug console") {
        _debugResponse.value = "…"
        val body = api.rawRequest(path)
        _debugResponse.value = body
        log("Debug console: GET $path")
    }

    // ---------- Joining another network ----------

    private val _networks = MutableStateFlow<List<GoProApi.WifiNetwork>>(emptyList())
    /** What the camera's last scan found. */
    val networks: StateFlow<List<GoProApi.WifiNetwork>> = _networks.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    fun scanNetworks() {
        if (_scanning.value) return
        _scanning.value = true
        launchSafe("Network scan") {
            _networks.value = emptyList()
            val id = api.startNetworkScan()
            repeat(12) {
                delay(2_500)
                val scan = api.networkScan()
                if (scan.id == id && scan.networks.isNotEmpty()) {
                    _networks.value = scan.networks
                    log("The camera found ${scan.networks.size} networks")
                    return@launchSafe
                }
            }
            log("The camera found no networks")
        }.invokeOnCompletion { _scanning.value = false }
    }

    /**
     * Asks the camera to join [network]. How the Session behaves afterwards isn't documented, so
     * each step and what the camera reports are logged.
     */
    fun joinNetwork(network: GoProApi.WifiNetwork, password: String) = launchSafe("Join network") {
        for ((name, send) in listOf("Save" to api::saveNetwork, "Join" to api::selectNetwork)) {
            try {
                send(network, password)
                log("$name ${network.ssid}: the camera accepted the request")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("$name ${network.ssid}: ${e.message}")
            }
        }
        var last = ""
        repeat(10) {
            delay(3_000)
            val report = try {
                val s = api.status().raw.optJSONObject("status")
                "network '${s?.optString("29")}', state ${s?.opt("19")}/${s?.opt("22")}/${s?.opt("24")}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "no answer on the camera's own network"
            }
            if (report != last) log("Camera reports: $report")
            last = report
        }
    }

    // ---------- Settings ----------

    private val _schema = MutableStateFlow<CameraSchema?>(null)
    val schema: StateFlow<CameraSchema?> = _schema.asStateFlow()

    private val _settingBusy = MutableStateFlow(false)
    val settingBusy: StateFlow<Boolean> = _settingBusy.asStateFlow()

    fun loadSchema() = launchSafe("Camera settings") {
        if (_schema.value == null) _schema.value = api.schema()
        _status.value = api.status()
    }

    fun applySetting(setting: CameraSchema.Setting, option: CameraSchema.Option) = change(setting.name) {
        api.changeSetting(setting.id, option.value)
        if (setting.id in PREVIEW_STREAM_SETTINGS && keepAliveJob?.isActive == true) {
            // Bit rate and window size are read by the camera's encoder only when a stream session
            // actually starts, not on the "restart" ping change() sends for every other setting.
            api.stopPreviewStream()
            delay(1_000)
            api.startPreviewStream()
        }
        val updated = refreshStatus()
        if (updated.settings[setting.id] == option.value) log("${setting.name} → ${option.label}")
        else log("${setting.name}: the camera didn't switch to ${option.label}")
    }

    fun setCaptureMode(mode: CaptureMode) = change("Mode") {
        api.setCaptureMode(mode)
        if (CaptureMode.from(refreshStatus()) == mode) log("Mode → ${mode.label}")
        else log("Mode: the camera didn't switch to ${mode.label}")
    }

    private suspend fun refreshStatus(): GoProApi.Status {
        delay(500)
        return api.status().also { _status.value = it }
    }

    private fun change(label: String, block: suspend () -> Unit) = launchSafe(label) {
        _settingBusy.value = true
        try {
            block()
            // Changing settings can interrupt the preview, so ask for it again.
            if (keepAliveJob?.isActive == true) api.startPreviewStream()
        } finally {
            _settingBusy.value = false
        }
    }

    // ---------- Preview ----------

    fun startPreview() = launchSafe("Preview") {
        keepAliveJob?.cancelAndJoin()
        val network = wifi.network.value
        if (macAddress.isNotBlank()) WakeOnLan.send(macAddress, network)
        // Listen before asking the camera to stream.
        keepAliveJob = launchSafe("Preview relay") {
            PreviewRelay.run(network) { seconds, packets, bytes ->
                val clients = _status.value?.raw?.optJSONObject("status")?.opt("31")
                log("Preview: $packets packets (${bytes / 1024} KB) from camera after ${seconds}s, status 31 = $clients")
            }
        }
        api.startPreviewStream()
        log("Preview stream requested")
    }

    fun stopPreview() {
        keepAliveJob?.cancel()
        keepAliveJob = null
        if (wifi.network.value != null) launchSafe("Stop preview") { api.stopPreviewStream() }
    }

    // ---------- Media ----------

    fun refreshMedia() = launchSafe("Media list") {
        _media.value = api.mediaList()
        log("${_media.value.size} files on camera")
        refreshDownloaded()
    }

    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    /** File names this app has saved on the phone. Files saved before dates were added to names have the camera's plain name. */
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()

    private suspend fun refreshDownloaded() {
        _downloaded.value = api.downloadedNames(getApplication<Application>())
    }

    private val notifier = DownloadNotifier(app)
    private val downloadQueue = ArrayDeque<GoProApi.MediaItem>()
    private var downloadWorker: Job? = null
    private var batchTotal = 0

    /** Queues a download. The camera serves one file at a time, so they run in turn; queued files show -1. */
    fun download(item: GoProApi.MediaItem) {
        if (item.name in _downloads.value) return
        downloadQueue.addLast(item)
        batchTotal++
        _downloads.value = _downloads.value + (item.name to -1f)
        if (downloadWorker?.isActive != true) downloadWorker = launchSafe("Downloads") { runDownloads() }
    }

    private suspend fun runDownloads() {
        var saved = 0
        var failed = 0
        var lastFolder = ""
        notifier.start("Starting")
        try {
            while (downloadQueue.isNotEmpty()) {
                val item = downloadQueue.removeFirst()
                val position = saved + failed + 1
                fun label(percent: Int) = "${item.name}: $percent%" +
                    if (batchTotal > 1) " ($position of $batchTotal)" else ""
                _downloads.value = _downloads.value + (item.name to 0f)
                notifier.update(label(0), 0)
                try {
                    api.download(getApplication<Application>(), item) { p ->
                        _downloads.value = _downloads.value + (item.name to p)
                        notifier.update(label((p * 100).toInt()), (p * 100).toInt())
                    }
                    log("Saved ${item.downloadName}")
                    refreshDownloaded()
                    saved++
                    lastFolder = if (item.isVideo) "Movies/SessionCam" else "Pictures/SessionCam"
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("Download ${item.name} failed: ${e.message}")
                    failed++
                } finally {
                    _downloads.value = _downloads.value - item.name
                }
            }
        } finally {
            // Also runs if cancelled: drop whatever is still waiting.
            _downloads.value = _downloads.value - downloadQueue.map { it.name }.toSet()
            downloadQueue.clear()
            batchTotal = 0
            val files = { n: Int -> if (n == 1) "1 file" else "$n files" }
            when {
                failed == 0 && saved > 0 -> notifier.finish("Download complete", "Saved ${files(saved)} to $lastFolder")
                saved > 0 -> notifier.finish("Download finished with errors", "Saved ${files(saved)}, ${files(failed)} failed")
                failed > 0 -> notifier.finish("Download failed", "${files(failed)} couldn't be saved. See the log in Settings.")
                else -> notifier.finish("Download stopped", "Nothing was saved")
            }
        }
    }

    private fun mediaKey(item: GoProApi.MediaItem) = "${item.folder}/${item.name}"

    private val _selectedMedia = MutableStateFlow<Set<String>>(emptySet())
    val selectedMedia: StateFlow<Set<String>> = _selectedMedia.asStateFlow()

    fun toggleMediaSelected(item: GoProApi.MediaItem) {
        val key = mediaKey(item)
        _selectedMedia.value =
            if (key in _selectedMedia.value) _selectedMedia.value - key else _selectedMedia.value + key
    }
    fun clearMediaSelection() { _selectedMedia.value = emptySet() }

    fun deleteMedia(item: GoProApi.MediaItem) = launchSafe("Delete ${item.name}") {
        api.delete(item)
        _media.value = _media.value - item
        log("Deleted ${item.name}")
    }

    fun deleteSelectedMedia() = launchSafe("Delete selected") {
        val toDelete = _media.value.filter { mediaKey(it) in _selectedMedia.value }
        toDelete.forEach { api.delete(it) }
        _media.value = _media.value - toDelete.toSet()
        log("Deleted ${toDelete.size} file(s)")
        _selectedMedia.value = emptySet()
    }

    private val _metadata = MutableStateFlow<String?>(null)
    val metadata: StateFlow<String?> = _metadata.asStateFlow()

    fun loadMetadata(item: GoProApi.MediaItem) = launchSafe("Metadata") { _metadata.value = api.metadata(item) }
    fun clearMetadata() { _metadata.value = null }

    override fun onCleared() {
        disconnect()
    }
}
