package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.ble.GoProBle.BleState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    val bleState by vm.ble.state.collectAsState()
    val found by vm.ble.found.collectAsState()
    val network by vm.wifi.network.collectAsState()
    val status by vm.status.collectAsState()
    val log by vm.log.collectAsState()

    val autoConnect by vm.autoConnect.collectAsState()
    val connecting by vm.connecting.collectAsState()
    // Re-read after connecting, since Bluetooth may have supplied them.
    var ssid by remember(network) { mutableStateOf(vm.ssid) }
    var password by remember(network) { mutableStateOf(vm.password) }
    var pin by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    // Re-read when the status changes, so an address learned from the camera shows up.
    var mac by remember(status == null) { mutableStateOf(vm.macAddress) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Step(1, "Connect with Bluetooth", info = Help.AUTO_CONNECT) {
            Text(bleLabel(bleState), style = MaterialTheme.typography.bodyMedium)
            AppButton({ vm.connectAutomatically(allowPairing = true) }, enabled = !connecting && network == null) {
                Text(if (connecting) "Connecting…" else if (network != null) "Connected" else "Connect with Bluetooth")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Connect when the app opens", Modifier.weight(1f))
                Switch(autoConnect, { vm.setAutoConnect(it) })
            }
        }

        Step(2, "Or join the camera's Wi-Fi yourself", info = Help.WIFI) {
            OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text("Camera SSID") }, singleLine = true)
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth(),
                label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            OutlinedTextField(
                mac, { mac = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Camera MAC (needed to wake it)") },
                supportingText = { Text("Filled in once the camera answers") },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (network == null) AppButton({ vm.connectWifi(ssid.trim(), password, mac) }, enabled = ssid.isNotBlank()) { Text("Connect") }
                else AppOutlinedButton({ vm.disconnectWifi() }) { Text("Disconnect") }
                AppOutlinedButton({ vm.wakeOverWifi(mac) }) { Text("Wake") }
                if (network != null) AppOutlinedButton({ vm.sleepCamera() }) { Text("Sleep") }
            }
            status?.let { s ->
                Column {
                    Text("Recording: ${if (s.recording) "yes" else "no"}")
                    s.batteryLevel?.let { Text("Battery: ${if (it == 4) "charging" else "$it / 3"}") }
                    s.videoSecondsLeft?.let { Text("Video time left: ${it / 60} min") }
                }
            }
        }

        Step(3, "Pair for live preview (first time only)", active = network != null, info = Help.PAIRING) {
            OutlinedTextField(
                pin, { pin = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(),
                label = { Text("Pairing PIN shown on the camera") }, singleLine = true, enabled = network != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            AppButton({ vm.pair(pin) }, enabled = network != null && pin.length == 4) { Text("Pair") }
        }

        Group("Bluetooth controls", "Pick a device, or send commands by hand") {
            Text(bleLabel(bleState), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (bleState == BleState.Scanning) AppOutlinedButton({ vm.ble.stopScan() }) { Text("Stop scan") }
                else AppButton({ vm.bleScan() }) { Text("Scan") }
                if (vm.lastBleAddress.isNotBlank() && bleState !is BleState.Ready)
                    AppOutlinedButton({ vm.bleConnect(vm.lastBleAddress) }) { Text("Reconnect last") }
                if (bleState is BleState.Ready || bleState is BleState.NoControlService)
                    AppOutlinedButton({ vm.ble.disconnect() }) { Text("Disconnect") }
            }
            found.forEach { d ->
                Text(
                    "${d.name}  ${d.address}${if (d.hasGoProService) "  ✓ control service" else ""}",
                    Modifier.fillMaxWidth().clickable { vm.bleConnect(d.address) }.padding(vertical = 10.dp),
                )
            }
            if (bleState is BleState.Ready) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppButton({ vm.bleWifiOn() }) { Text("Camera Wi-Fi on") }
                    AppOutlinedButton({ vm.bleShutter(true) }) { Text("Record") }
                    AppOutlinedButton({ vm.bleShutter(false) }) { Text("Stop") }
                    AppOutlinedButton({ vm.bleSleep() }) { Text("Sleep") }
                }
            }
        }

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
                Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                // Long-press to select part of it.
                SelectionContainer {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        log.asReversed().take(60).forEach {
                            Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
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
