package space.galaxyone.sessioncam.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.ParcelUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Minimal GoPro BLE client.
 *
 * On pre-HERO9 cameras BLE is only a side channel: wake the camera, switch its
 * Wi-Fi access point on/off and (on some models) trigger the shutter. Video and
 * media always go over Wi-Fi.
 *
 * The HERO4 Session may not expose the GoPro control service at all; if service
 * 0xFEA6 is missing after connecting, state becomes [BleState.NoControlService].
 */
@SuppressLint("MissingPermission") // Permissions are requested in MainActivity before any call.
class GoProBle(private val context: Context, private val log: (String) -> Unit) {

    companion object {
        val SERVICE: UUID = UUID.fromString("0000fea6-0000-1000-8000-00805f9b34fb")
        val COMMAND: UUID = UUID.fromString("b5f90072-aa8d-11e3-9046-0002a5d5c51b")
        val COMMAND_RESPONSE: UUID = UUID.fromString("b5f90073-aa8d-11e3-9046-0002a5d5c51b")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        // The camera's Wi-Fi details, readable once paired.
        val WIFI_SERVICE: UUID = UUID.fromString("b5f90001-aa8d-11e3-9046-0002a5d5c51b")
        val WIFI_NAME: UUID = UUID.fromString("b5f90002-aa8d-11e3-9046-0002a5d5c51b")
        val WIFI_PASSWORD: UUID = UUID.fromString("b5f90003-aa8d-11e3-9046-0002a5d5c51b")

        // Single-packet messages: [payload length, command id, param length, param]
        val WIFI_AP_ON = bytes(0x03, 0x17, 0x01, 0x01)
        val WIFI_AP_OFF = bytes(0x03, 0x17, 0x01, 0x00)

        private val BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        private val BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        fun hex(b: ByteArray) = b.joinToString(" ") { "%02X".format(it) }
    }

    data class Found(val name: String, val address: String, val hasGoProService: Boolean)

    sealed interface BleState {
        data object Idle : BleState
        data object Scanning : BleState
        data class Connecting(val address: String) : BleState
        data object Bonding : BleState
        data object Ready : BleState
        data object NoControlService : BleState
        data class Error(val message: String) : BleState
    }

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    private val _state = MutableStateFlow<BleState>(BleState.Idle)
    val state: StateFlow<BleState> = _state.asStateFlow()

    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private val opLock = Mutex()
    private var pendingOp: CompletableDeferred<Int>? = null
    private var servicesReady: CompletableDeferred<Boolean>? = null
    private var lastRead: ByteArray? = null
    private val connectLock = Mutex()

    private val _battery = MutableStateFlow<Int?>(null)
    /** Battery charge in percent as last read over Bluetooth, or null while unknown. */
    val battery: StateFlow<Int?> = _battery.asStateFlow()

    val isConnected: Boolean
        get() = _state.value == BleState.Ready || _state.value == BleState.NoControlService

    /** Devices as the scan reported them, which keeps their LE address type. */
    private val scanned = mutableMapOf<String, BluetoothDevice>()

    // ---------- Scanning ----------

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name ?: return
            val hasService = result.scanRecord?.serviceUuids?.contains(ParcelUuid(SERVICE)) == true
            val looksLikeGoPro = hasService || name.contains("GoPro", true) || name.contains("HERO", true)
            if (!looksLikeGoPro) return
            val entry = Found(name, result.device.address, hasService)
            scanned[entry.address] = result.device
            _found.value = (_found.value.filterNot { it.address == entry.address } + entry)
                .sortedByDescending { it.hasGoProService }
        }

        override fun onScanFailed(errorCode: Int) {
            _state.value = BleState.Error("Scan failed ($errorCode)")
        }
    }

    fun startScan() {
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null || adapter?.isEnabled != true) {
            _state.value = BleState.Error("Bluetooth is off")
            return
        }
        _found.value = emptyList()
        _state.value = BleState.Scanning
        log("BLE: scanning — put the camera in pairing mode (Wi-Fi menu → app/RC)")
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
    }

    fun stopScan() {
        adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        if (_state.value == BleState.Scanning) _state.value = BleState.Idle
    }

    /** Cameras this phone is already paired with, plus any paired device at one of [knownAddresses]. */
    fun pairedCameras(knownAddresses: Collection<String> = emptyList()): List<BluetoothDevice> =
        adapter?.bondedDevices.orEmpty().filter {
            it.address in knownAddresses || it.name?.startsWith("GoPro", ignoreCase = true) == true
        }

    /** The device for an address, preferring the scan's copy, which keeps the LE address type. */
    fun device(address: String): BluetoothDevice? =
        scanned[address] ?: adapter?.bondedDevices?.firstOrNull { it.address == address }

    /** Scans until a camera is heard, or returns null after [timeoutMs]. */
    suspend fun scanForCamera(timeoutMs: Long = 20_000): BluetoothDevice? {
        startScan()
        if (_state.value != BleState.Scanning) return null
        val first = withTimeoutOrNull(timeoutMs) { found.first { it.isNotEmpty() }.first() }
        stopScan()
        return first?.let { scanned[it.address] }
    }

    // ---------- Connect + bond + discover ----------

    /** Connects over LE, pairs if needed, and returns whether the camera is ready to be used. */
    suspend fun connect(device: BluetoothDevice): Boolean = connectLock.withLock { open(device) }

    private suspend fun open(device: BluetoothDevice): Boolean {
        stopScan()
        disconnect()
        _state.value = BleState.Connecting(device.address)

        val ready = CompletableDeferred<Boolean>()
        servicesReady = ready
        // Connecting before pairing makes Android pair over LE, the only way the camera accepts.
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)

        val hasService = try {
            withTimeout(20_000) { ready.await() }
        } catch (e: TimeoutCancellationException) {
            return fail("Connection timed out. Is the camera's wireless on?")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail("Connection failed: ${e.message}")
        }

        if (device.bondState != BluetoothDevice.BOND_BONDED) {
            _state.value = BleState.Bonding
            log("BLE: pairing — enter the PIN shown on the camera when Android asks")
            if (!pairOverLe(device)) return fail("Pairing failed. Start app pairing on the camera for a new PIN.")
        }

        if (!hasService) {
            log("BLE: connected, but service 0xFEA6 is missing — camera controls over Bluetooth are unavailable")
            _state.value = BleState.NoControlService
        } else {
            enableResponses()
            _state.value = BleState.Ready
            log("BLE: ready")
        }
        readBattery()
        return true
    }

    @Suppress("DEPRECATION")
    suspend fun readBattery() {
        val g = gatt ?: return
        val c = g.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL) ?: return
        lastRead = null
        if (runOp { g.readCharacteristic(c) } != BluetoothGatt.GATT_SUCCESS) return
        lastRead?.firstOrNull()?.toInt()?.takeIf { it in 0..100 }?.let { _battery.value = it }
    }

    private fun fail(message: String): Boolean {
        disconnect()
        _state.value = BleState.Error(message)
        log("BLE: $message")
        return false
    }

    /**
     * Reads a text value from the camera's Wi-Fi service. Tries a few times, logging why each
     * attempt failed, and returns null if none worked.
     */
    @Suppress("DEPRECATION")
    suspend fun readWifiText(characteristic: UUID): String? {
        val label = characteristic.toString().take(8)
        repeat(3) { attempt ->
            if (attempt > 0) delay(1_500)
            val g = gatt
            if (g == null) {
                log("BLE: can't read $label, not connected")
                return null
            }
            val c = g.getService(WIFI_SERVICE)?.getCharacteristic(characteristic)
            if (c == null) {
                log("BLE: $label not listed. Services: ${g.services.joinToString { it.uuid.toString().take(8) }}")
                rediscover(g)
            } else {
                lastRead = null
                var started = false
                val status = runOp { g.readCharacteristic(c).also { started = it } }
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    lastRead?.decodeToString()?.trimEnd('\u0000')?.takeIf { it.isNotBlank() }?.let { return it }
                    log("BLE: $label is empty")
                } else {
                    val why = when {
                        !started -> "Android didn't start the read"
                        status == -1 -> "no answer"
                        else -> "status $status"
                    }
                    log("BLE: reading $label failed: $why")
                }
            }
        }
        return null
    }

    private suspend fun rediscover(g: BluetoothGatt) {
        val ready = CompletableDeferred<Boolean>()
        servicesReady = ready
        if (g.discoverServices()) withTimeoutOrNull(10_000) { runCatching { ready.await() } }
    }

    fun disconnect() {
        gatt?.disconnect()
        gatt?.close()
        gatt = null
        _battery.value = null
        _state.value = BleState.Idle
    }

    /**
     * Pairs over the LE link that's already open. Android reports this camera as dual-mode, and
     * createBond() then leaves the transport to Android, which the camera's PIN doesn't work with.
     * Reading a protected value instead makes Android pair on the connection used for the read.
     */
    @Suppress("DEPRECATION")
    private suspend fun pairOverLe(device: BluetoothDevice): Boolean = coroutineScope {
        val started = CompletableDeferred<Unit>()
        val result = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            @Suppress("DEPRECATION")
            override fun onReceive(c: Context, intent: Intent) {
                val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                else intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                if (d?.address != device.address) return
                if (intent.action == BluetoothDevice.ACTION_PAIRING_REQUEST) {
                    val variant = intent.getIntExtra(BluetoothDevice.EXTRA_PAIRING_VARIANT, -1)
                    log("BLE: Android is asking for ${pairingVariant(variant)} (variant $variant)")
                    return
                }
                when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)) {
                    BluetoothDevice.BOND_BONDING -> {
                        log("BLE: pairing started (device type ${d.type})")
                        started.complete(Unit)
                    }
                    BluetoothDevice.BOND_BONDED -> result.complete(true)
                    BluetoothDevice.BOND_NONE -> {
                        // Not in the public API, but Android includes it with a failed pairing.
                        val reason = intent.getIntExtra("android.bluetooth.device.extra.REASON", -1)
                        log("BLE: Android ended pairing: ${unbondReason(reason)} (reason $reason)")
                        result.complete(false)
                    }
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        filter.addAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        else context.registerReceiver(receiver, filter)
        var trigger: Job? = null
        try {
            val g = gatt
            val protectedValue = g?.getService(WIFI_SERVICE)?.getCharacteristic(WIFI_NAME)
            if (g != null && protectedValue != null) {
                log("BLE: starting LE pairing")
                trigger = launch { runOp(60_000) { g.readCharacteristic(protectedValue) } }
            }
            if (withTimeoutOrNull(8_000) { started.await() } == null && device.bondState == BluetoothDevice.BOND_NONE) {
                log("BLE: reading didn't start pairing, asking Android for LE pairing directly")
                if (!createLeBond(device)) log("BLE: Android wouldn't start pairing")
            }
            val paired = withTimeout(60_000) { result.await() }
            // Let the read that started pairing finish before anything else uses the connection.
            if (paired) withTimeoutOrNull(5_000) { trigger?.join() }
            paired
        } catch (e: TimeoutCancellationException) {
            log("BLE: pairing didn't finish in time")
            false
        } finally {
            trigger?.cancel()
            context.unregisterReceiver(receiver)
        }
    }

    /** createBond(transport) isn't in the public API, so this may be refused on some Android versions. */
    private fun createLeBond(device: BluetoothDevice): Boolean = runCatching {
        BluetoothDevice::class.java.getMethod("createBond", Int::class.javaPrimitiveType)
            .invoke(device, BluetoothDevice.TRANSPORT_LE) as Boolean
    }.getOrDefault(false)

    private fun pairingVariant(variant: Int) = when (variant) {
        0 -> "a PIN"
        1 -> "a passkey"
        2 -> "confirmation of a code"
        3 -> "consent to pair"
        4 -> "a passkey to be shown"
        5 -> "a PIN to be shown"
        else -> "something else"
    }

    private fun unbondReason(reason: Int) = when (reason) {
        1 -> "authentication failed"
        2 -> "rejected by the camera"
        3 -> "cancelled"
        4 -> "camera not reachable"
        5 -> "discovery in progress"
        6 -> "timed out"
        7 -> "too many attempts"
        8 -> "cancelled by the camera"
        9 -> "pairing removed"
        else -> "unknown reason"
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> g.discoverServices()
                BluetoothProfile.STATE_DISCONNECTED -> {
                    log("BLE: disconnected (status $status)")
                    servicesReady?.completeExceptionally(IllegalStateException("disconnected"))
                    pendingOp?.complete(-1)
                    _battery.value = null
                    if (isConnected) _state.value = BleState.Idle
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            servicesReady?.complete(g.getService(SERVICE)?.getCharacteristic(COMMAND) != null)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            pendingOp?.complete(status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            pendingOp?.complete(status)
        }

        // API 33+
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            lastRead = value
            pendingOp?.complete(status)
        }

        // API < 33
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION")
            lastRead = c.value
            pendingOp?.complete(status)
        }

        // API 33+
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            onResponse(value)
        }

        // API < 33
        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT >= 33) return
            @Suppress("DEPRECATION")
            val v = c.value ?: return
            onResponse(v)
        }
    }

    private fun onResponse(v: ByteArray) {
        // [len, command id, status, ...]; status 0 = success
        val msg = if (v.size >= 3) {
            val st = v[2].toInt()
            "cmd 0x%02X → %s".format(v[1], if (st == 0) "OK" else "error $st")
        } else hex(v)
        log("BLE: response $msg")
    }

    // ---------- Writes (serialized; Android GATT allows one op at a time) ----------

    @Suppress("DEPRECATION")
    private suspend fun enableResponses() {
        val g = gatt ?: return
        val c = g.getService(SERVICE)?.getCharacteristic(COMMAND_RESPONSE) ?: return
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(CCCD) ?: return
        runOp {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(d)
            }
        }
    }

    @Suppress("DEPRECATION")
    suspend fun send(payload: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = g.getService(SERVICE)?.getCharacteristic(COMMAND) ?: return false
        log("BLE: send ${hex(payload)}")
        val status = runOp {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                    BluetoothGatt.GATT_SUCCESS
            } else {
                c.value = payload
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                g.writeCharacteristic(c)
            }
        }
        return status == BluetoothGatt.GATT_SUCCESS
    }

    private suspend fun runOp(timeoutMs: Long = 5_000, start: () -> Boolean): Int = opLock.withLock {
        val op = CompletableDeferred<Int>()
        pendingOp = op
        if (!start()) { pendingOp = null; return@withLock -1 }
        try {
            withTimeout(timeoutMs) { op.await() }
        } catch (e: Exception) {
            -1
        } finally {
            pendingOp = null
        }
    }
}
