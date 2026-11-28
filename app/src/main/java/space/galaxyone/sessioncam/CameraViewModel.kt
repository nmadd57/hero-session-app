package space.galaxyone.sessioncam

import android.app.Application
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import space.galaxyone.sessioncam.api.GoProApi
import space.galaxyone.sessioncam.api.CameraSchema
import space.galaxyone.sessioncam.api.CaptureMode
import space.galaxyone.sessioncam.ble.GoProBle
import space.galaxyone.sessioncam.stream.PreviewRelay
import space.galaxyone.sessioncam.wifi.CameraWifi
import space.galaxyone.sessioncam.wifi.WakeOnLan
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val ATTEMPTS = 5

class CameraViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("camera", Context.MODE_PRIVATE)

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    fun log(line: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        _log.value = (_log.value + listOf("$t  $line")).takeLast(200)
    }

    val ble = GoProBle(app) { log(it) }
    val wifi = CameraWifi(app) { log(it) }
    val api = GoProApi { wifi.network.value }

    // ---------- Saved settings ----------

    var ssid by prefString("ssid", "")
    var password by prefString("password", "goprohero")
    var macAddress by prefString("mac", "")
        private set
    var lastBleAddress by prefString("ble", "")
    private var autoConnectSetting by prefString("auto", "on")

    private fun prefString(key: String, default: String) =
        object : kotlin.properties.ReadWriteProperty<Any?, String> {
            override fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>) =
                prefs.getString(key, default) ?: default
            override fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: String) =
                prefs.edit().putString(key, value).apply()
        }

    // ---------- Camera state ----------

    private val _status = MutableStateFlow<GoProApi.Status?>(null)
    val status: StateFlow<GoProApi.Status?> = _status.asStateFlow()

    private val _media = MutableStateFlow<List<GoProApi.MediaItem>>(emptyList())
    val media: StateFlow<List<GoProApi.MediaItem>> = _media.asStateFlow()

    private val _downloads = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloads: StateFlow<Map<String, Float>> = _downloads.asStateFlow()

    private var statusJob: Job? = null
    private var keepAliveJob: Job? = null

    private fun launchSafe(label: String, block: suspend () -> Unit) = viewModelScope.launch {
        try { block() } catch (e: CancellationException) { throw e } catch (e: Exception) { log("$label failed: ${e.message}") }
    }

    // ---------- BLE ----------

    fun bleScan() = ble.startScan()
    fun bleConnect(address: String) = launchSafe("BLE connect") {
        if (ble.connect(address)) lastBleAddress = address
    }
    fun bleWifiOn() = launchSafe("BLE Wi-Fi on") { ble.send(GoProBle.WIFI_AP_ON) }
    fun bleShutter(on: Boolean) = launchSafe("BLE shutter") {
        ble.send(if (on) GoProBle.SHUTTER_ON else GoProBle.SHUTTER_OFF)
    }
    fun bleSleep() = launchSafe("BLE sleep") { ble.send(GoProBle.SLEEP) }

    // ---------- Automatic connection ----------

    private val _autoConnect = MutableStateFlow(autoConnectSetting == "on")
    val autoConnect: StateFlow<Boolean> = _autoConnect.asStateFlow()

    private val _connecting = MutableStateFlow(false)
    val connecting: StateFlow<Boolean> = _connecting.asStateFlow()

    private var connectJob: Job? = null
    private var launched = false

    fun setAutoConnect(on: Boolean) {
        autoConnectSetting = if (on) "on" else "off"
        _autoConnect.value = on
    }

    /** Runs once, after the Bluetooth permission request has been answered. */
    fun onAppReady() {
        if (launched) return
        launched = true
        if (_autoConnect.value) connectAutomatically(allowPairing = false)
    }

    /**
     * Finds the camera over Bluetooth, turns its Wi-Fi on, reads the network name and password,
     * and joins. With [allowPairing] off, only a camera that's already paired is used, so opening
     * the app never raises a pairing prompt. If Bluetooth gets nowhere, the saved network is tried.
     */
    fun connectAutomatically(allowPairing: Boolean) {
        if (connectJob?.isActive == true || wifi.network.value != null) return
        connectJob = launchSafe("Automatic connection") {
            _connecting.value = true
            try {
                if (!joinUsingBluetooth(allowPairing) && ssid.isNotBlank()) {
                    log("Trying the saved network $ssid")
                    connectWifi(ssid, password, "")
                }
            } finally {
                _connecting.value = false
            }
        }
    }

    private suspend fun joinUsingBluetooth(allowPairing: Boolean): Boolean {
        val device = try {
            ble.pairedCamera(lastBleAddress) ?: if (allowPairing) ble.scanForCamera() else null
        } catch (e: SecurityException) {
            log("Bluetooth permission is needed to connect automatically")
            return false
        }
        if (device == null) {
            log(
                if (allowPairing) "No camera found over Bluetooth. Start app pairing on the camera and try again."
                else "No paired camera yet. Tap Connect with Bluetooth to set it up."
            )
            return false
        }
        if (!ble.connect(device)) return false
        lastBleAddress = device.address

        val name = ble.readWifiText(GoProBle.WIFI_NAME)
        val passphrase = name?.let { ble.readWifiText(GoProBle.WIFI_PASSWORD) }
        if (!ble.send(GoProBle.WIFI_AP_ON)) log("BLE: couldn't ask the camera to turn Wi-Fi on")
        if (name == null || passphrase == null) {
            log("BLE: couldn't read the Wi-Fi details. If this keeps happening, forget the camera in Android's Bluetooth settings and set it up again.")
            return false
        }
        log("BLE: camera network is $name")
        connectWifi(name, passphrase, "")
        return true
    }

    // ---------- Wi-Fi ----------

    fun connectWifi(ssid: String, password: String, mac: String) {
        this.ssid = ssid
        this.password = password
        if (mac.isNotBlank()) macAddress = mac.trim()
        wifi.connect(ssid, password)
        statusJob?.cancel()
        statusJob = viewModelScope.launch {
            // Wait for the network, then poll status every few seconds.
            wifi.network.collect { net ->
                if (net == null) return@collect
                onCameraReachable()
                while (isActive && wifi.network.value != null) {
                    runCatching { _status.value = api.status() }
                    delay(3_000)
                }
            }
        }
    }

    fun disconnectWifi() {
        statusJob?.cancel()
        stopPreview()
        wifi.disconnect()
        _status.value = null
    }

    /**
     * The HERO4 Session can have its Wi-Fi up while ignoring requests until it gets a magic
     * packet, so send one before each attempt.
     */
    private suspend fun onCameraReachable() {
        if (macAddress.isBlank()) log("No camera MAC saved, so no wake packet can be sent. Enter it under Camera MAC.")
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
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e.message
                if (wifi.network.value == null) break
                log("No answer from camera (attempt $attempt of $ATTEMPTS)")
            }
        }
        log("Camera not answering on ${GoProApi.HOST}: $failure")
    }

    fun pair(pin: String) = launchSafe("Pairing") {
        api.pair(pin, Build.MODEL)
        log("Paired with camera")
        onCameraReachable()
    }

    fun wakeOverWifi(mac: String) = launchSafe("Wake-on-LAN") {
        if (mac.isNotBlank()) macAddress = mac.trim()
        if (macAddress.isBlank()) {
            log("Wake-on-LAN: enter the camera's MAC under Camera MAC")
            return@launchSafe
        }
        WakeOnLan.send(macAddress, wifi.network.value)
        log("Wake-on-LAN sent to $macAddress")
    }

    // ---------- Camera controls ----------

    fun shutter(on: Boolean) = launchSafe("Shutter") { api.shutter(on); log(if (on) "Recording" else "Stopped") }
    fun syncClock() = launchSafe("Set clock") { api.setClock(Calendar.getInstance()); log("Camera clock set") }

    fun changeWifi(name: String, newPassword: String) = launchSafe("Wi-Fi change") {
        api.setWifi(name, newPassword)
        ssid = name
        password = newPassword
        disconnectWifi()
        log("Wi-Fi details changed. Turn the camera's wireless off and on, then connect to $name.")
    }
    fun locate(on: Boolean) = launchSafe("Locate") { api.locate(on) }
    fun sleepCamera() = launchSafe("Sleep") { api.sleep(); log("Camera sleeping") }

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
    }

    fun download(item: GoProApi.MediaItem) = launchSafe("Download ${item.name}") {
        _downloads.value = _downloads.value + (item.name to 0f)
        try {
            api.download(getApplication<Application>(), item) { p -> _downloads.value = _downloads.value + (item.name to p) }
            log("Saved ${item.name}")
        } finally {
            _downloads.value = _downloads.value - item.name
        }
    }

    override fun onCleared() {
        stopPreview()
        ble.disconnect()
        wifi.disconnect()
    }
}
