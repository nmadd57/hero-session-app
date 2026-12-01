package space.galaxyone.sessioncam.car

import android.content.Context
import android.graphics.Bitmap
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import space.galaxyone.sessioncam.CameraStore
import space.galaxyone.sessioncam.SavedCamera
import space.galaxyone.sessioncam.api.CameraSchema
import space.galaxyone.sessioncam.api.CaptureMode
import space.galaxyone.sessioncam.api.GoProApi
import space.galaxyone.sessioncam.stream.PreviewRelay
import space.galaxyone.sessioncam.wifi.CameraWifi
import space.galaxyone.sessioncam.wifi.WakeOnLan

/**
 * The car screens' own connection to the camera, independent of whether the phone's own
 * Activity/CameraViewModel is running — Android Auto can be the only thing open.
 *
 * Reuses the same saved cameras (same SharedPreferences) and the same Wi-Fi/HTTP classes
 * as the phone UI, but keeps its own instances: a Service-hosted car Session can't safely
 * reach into an Activity's ViewModel.
 */
class CarConnection(private val context: Context, owner: LifecycleOwner) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val store = CameraStore(context.getSharedPreferences("camera", Context.MODE_PRIVATE))
    private val wifi = CameraWifi(context) { log(it) }
    val api = GoProApi { wifi.network.value }

    private val _log = MutableStateFlow("Connecting…")
    val log: StateFlow<String> = _log.asStateFlow()
    private fun log(line: String) { _log.value = line }

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _status = MutableStateFlow<GoProApi.Status?>(null)
    val status: StateFlow<GoProApi.Status?> = _status.asStateFlow()

    private val _schema = MutableStateFlow<CameraSchema?>(null)
    val schema: StateFlow<CameraSchema?> = _schema.asStateFlow()

    private val _locating = MutableStateFlow(false)
    val locating: StateFlow<Boolean> = _locating.asStateFlow()

    private var camera: SavedCamera? = null
    private var pollJob: Job? = null

    init {
        owner.lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) = scope.cancel()
        })
        connect()
    }

    fun connect() = scope.launch {
        val saved = store.get(store.lastId) ?: store.cameras.value.firstOrNull()
        camera = saved
        if (saved == null) {
            log("No camera saved yet. Add one from the phone app first.")
            return@launch
        }
        log("Connecting to ${saved.name}…")
        if (saved.mac.isNotBlank()) WakeOnLan.send(saved.mac, wifi.network.value)
        val joined = runCatching { wifi.connect(saved.ssid, saved.password).await() }.getOrDefault(false)
        if (joined != true) {
            log("Couldn't reach ${saved.ssid}. Check the camera's Wi-Fi is on.")
            return@launch
        }
        _connected.value = true
        log("Connected to ${saved.name}")
        runCatching { api.syncClockIfIdle() }
        runCatching { _schema.value = api.schema() }
        startPolling()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (true) {
                runCatching { _status.value = api.status() }
                delay(5_000)
            }
        }
    }

    fun toggleRecord() = scope.launch {
        val wasRecording = _status.value?.recording == true
        runCatching { api.shutter(!wasRecording) }
        delay(500)
        runCatching { _status.value = api.status() }
        if (!wasRecording) captureFrame() // starting now: grab a still to confirm framing
    }

    private val _lastFrame = MutableStateFlow<Bitmap?>(null)
    val lastFrame: StateFlow<Bitmap?> = _lastFrame.asStateFlow()

    private val _capturingFrame = MutableStateFlow(false)
    val capturingFrame: StateFlow<Boolean> = _capturingFrame.asStateFlow()

    /** Experimental: decodes one frame from the live preview with no on-screen view (see FrameGrabber). */
    fun captureFrame() = scope.launch {
        if (_capturingFrame.value || !_connected.value) return@launch
        _capturingFrame.value = true
        val relay = scope.launch { runCatching { PreviewRelay.run(wifi.network.value) { _, _, _ -> } } }
        try {
            runCatching { api.startPreviewStream() }
            _lastFrame.value = FrameGrabber.grabOneFrame(context)
        } finally {
            relay.cancel()
            runCatching { api.stopPreviewStream() }
            _capturingFrame.value = false
        }
    }

    fun setLocate(on: Boolean) = scope.launch {
        runCatching { api.locate(on) }
        _locating.value = on
    }

    fun tagMoment() = scope.launch { runCatching { api.tagMoment() } }

    fun setCaptureMode(mode: CaptureMode) = scope.launch {
        runCatching { api.setCaptureMode(mode) }
        delay(500)
        runCatching { _status.value = api.status() }
    }

    fun applySetting(setting: CameraSchema.Setting, option: CameraSchema.Option) = scope.launch {
        runCatching { api.changeSetting(setting.id, option.value) }
        delay(500)
        runCatching { _status.value = api.status() }
    }

    val currentMode: CaptureMode?
        get() = _status.value?.let { CaptureMode.from(it) }
}
