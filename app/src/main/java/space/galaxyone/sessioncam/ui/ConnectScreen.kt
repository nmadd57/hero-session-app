package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.ble.GoProBle.BleState

@Composable
fun ConnectScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        AddCameraCard(vm)
        CurrentCameraCard(vm)
        ManualGroup(vm)
        LogSection(vm)
        Spacer(Modifier.height(24.dp))
    }
}

/** Finding a camera over Bluetooth and adding it. */
@Composable
private fun AddCameraCard(vm: CameraViewModel) {
    val connecting by vm.connecting.collectAsState()
    val bleState by vm.ble.state.collectAsState()
    val found by vm.ble.found.collectAsState()

    Panel("Add a camera", info = Help.ADD_CAMERA) {
        Text("Start app pairing on the camera, then search for it.")
        if (connecting) Text("Connecting…")
        when (bleState) {
            BleState.Scanning, BleState.Bonding, is BleState.Error -> Text(bleLabel(bleState))
            else -> Unit
        }
        // Offered when a scan turned up more than one camera.
        if (found.size > 1 && !connecting) {
            found.forEach { d ->
                AppOutlinedButton({ vm.addFound(d.address) }, Modifier.fillMaxWidth()) { Text("Add ${d.name}  ${d.address}") }
            }
        }
        AppButton({ vm.addCamera() }, Modifier.fillMaxWidth(), enabled = !connecting) { Text("Search for camera") }
        Text(
            "When Android asks for the PIN, type 00 and then the camera's 4 digits.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Status and controls for the camera in use. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CurrentCameraCard(vm: CameraViewModel) {
    val cameras by vm.cameras.collectAsState()
    val activeId by vm.activeId.collectAsState()
    val network by vm.wifi.network.collectAsState()
    val status by vm.status.collectAsState()
    val battery by vm.ble.battery.collectAsState()
    val bleState by vm.ble.state.collectAsState()
    val connected = network != null
    val bleConnected = bleState == BleState.Ready || bleState == BleState.NoControlService
    var shuttingDown by remember { mutableStateOf(false) }

    Panel(cameras.firstOrNull { it.id == activeId }?.name ?: "Camera") {
        Text("Wi-Fi: ${if (connected) "connected" else "not connected"}")
        Text("Bluetooth: ${if (bleConnected) "connected" else "not connected"}")
        Text("Battery: ${battery?.let { "$it%" } ?: "needs Bluetooth"}")
        status?.let { s ->
            Text("Recording: ${if (s.recording) "yes" else "no"}")
            s.videoSecondsLeft?.let { Text("Video time left: ${it / 60} min") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Power", Modifier.weight(1f))
            InfoButton("Power", Help.POWER)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton({ vm.disconnect() }, enabled = connected || bleConnected) { Text("Disconnect") }
            AppOutlinedButton({ vm.wake() }, enabled = connected) { Text("Wake") }
            AppOutlinedButton({ vm.sleepCamera() }, enabled = connected) { Text("Sleep") }
            AppOutlinedButton({ shuttingDown = true }, enabled = connected) { Text("Shutdown") }
        }
    }

    if (shuttingDown) {
        AlertDialog(
            onDismissRequest = { shuttingDown = false },
            title = { Text("Shut the camera down?") },
            text = {
                Text(
                    "A hard power-off, the same as holding the shutter button until the camera switches off. " +
                        "Not standby: anything unsaved stops immediately, and you'll need to press the camera's " +
                        "own button to turn it back on."
                )
            },
            confirmButton = { TextButton({ shuttingDown = false; vm.shutdownCamera() }) { Text("Shutdown") } },
            dismissButton = { TextButton({ shuttingDown = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ManualGroup(vm: CameraViewModel) {
    val network by vm.wifi.network.collectAsState()
    val connecting by vm.connecting.collectAsState()
    var ssid by remember(network) { mutableStateOf(vm.activeSsid) }
    var password by remember { mutableStateOf("") }
    var mac by remember(network) { mutableStateOf(vm.activeMac) }
    var pin by remember { mutableStateOf("") }

    Group("Manual connection and pairing", "Backup, and the one-time pairing for live preview") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Join the camera's Wi-Fi", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            InfoButton("Manual connection", Help.WIFI)
        }
        OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text("Camera SSID") }, singleLine = true)
        OutlinedTextField(
            password, { password = it }, Modifier.fillMaxWidth(),
            label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        OutlinedTextField(mac, { mac = it }, Modifier.fillMaxWidth(), label = { Text("Camera MAC (optional)") }, singleLine = true)
        AppButton(
            { vm.connectManually(ssid.trim(), password, mac) },
            enabled = !connecting && ssid.isNotBlank() && password.length >= 8,
        ) { Text("Connect") }

        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pair for live preview (first time only)", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            InfoButton("Pairing", Help.PAIRING)
        }
        OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(),
            label = { Text("4-digit PIN shown on the camera") }, singleLine = true, enabled = network != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        AppButton({ vm.pair(pin) }, enabled = network != null && pin.length == 4) { Text("Pair") }
    }
}

@Composable
private fun LogSection(vm: CameraViewModel) {
    val log by vm.log.collectAsState()
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Log", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        // Copies the whole log, oldest line first.
        AppOutlinedButton(
            { clipboard.setText(AnnotatedString(log.joinToString("\n"))) },
            enabled = log.isNotEmpty(),
        ) { Text("Copy log") }
    }
    if (log.isNotEmpty()) {
        Surface(
            Modifier.fillMaxWidth().height(300.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            // Newest first. Long-press to select part of it.
            SelectionContainer(Modifier.verticalScrollbar(scroll, MaterialTheme.colorScheme.onSurfaceVariant)) {
                Column(
                    Modifier.verticalScroll(scroll).padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    log.asReversed().forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                }
            }
        }
    }
}

/** A scroll position marker down the right edge. */
private fun Modifier.verticalScrollbar(state: ScrollState, color: Color) = drawWithContent {
    drawContent()
    val range = state.maxValue
    if (range <= 0 || range == Int.MAX_VALUE) return@drawWithContent
    val thumb = (size.height * size.height / (size.height + range)).coerceAtLeast(32.dp.toPx())
    val top = (size.height - thumb) * state.value / range
    drawRoundRect(
        color, topLeft = Offset(size.width - 8.dp.toPx(), top), size = Size(4.dp.toPx(), thumb),
        cornerRadius = CornerRadius(2.dp.toPx()),
    )
}

private fun bleLabel(s: BleState) = when (s) {
    BleState.Idle -> "Not connected"
    BleState.Scanning -> "Scanning… tap your camera below"
    is BleState.Connecting -> "Connecting to ${s.address}…"
    BleState.Bonding -> "Pairing — accept on the phone, keep the camera in pairing mode"
    BleState.Ready -> "Connected"
    BleState.NoControlService -> "Connected, but this camera has no BLE control service. Use Wi-Fi only."
    is BleState.Error -> "Error: ${s.message}"
}
