package space.galaxyone.sessioncam.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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

    var ssid by remember { mutableStateOf(vm.ssid) }
    var password by remember { mutableStateOf(vm.password) }
    var pin by remember { mutableStateOf("") }
    // Re-read when the status changes, so an address learned from the camera shows up.
    var mac by remember(status == null) { mutableStateOf(vm.macAddress) }
    val clipboard = LocalClipboardManager.current

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Bluetooth ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Bluetooth (optional: wake + Wi-Fi on)", style = MaterialTheme.typography.titleMedium)
                Text(bleLabel(bleState), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bleState == BleState.Scanning) OutlinedButton({ vm.ble.stopScan() }) { Text("Stop scan") }
                    else Button({ vm.bleScan() }) { Text("Scan") }
                    if (vm.lastBleAddress.isNotBlank() && bleState !is BleState.Ready)
                        OutlinedButton({ vm.bleConnect(vm.lastBleAddress) }) { Text("Reconnect last") }
                    if (bleState is BleState.Ready || bleState is BleState.NoControlService)
                        OutlinedButton({ vm.ble.disconnect() }) { Text("Disconnect") }
                }
                found.forEach { d ->
                    Text(
                        "${d.name}  ${d.address}${if (d.hasGoProService) "  ✓ control service" else ""}",
                        Modifier.fillMaxWidth().clickable { vm.bleConnect(d.address) }.padding(vertical = 6.dp),
                    )
                }
                if (bleState is BleState.Ready) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({ vm.bleWifiOn() }) { Text("Camera Wi-Fi on") }
                        OutlinedButton({ vm.bleShutter(true) }) { Text("Record") }
                        OutlinedButton({ vm.bleShutter(false) }) { Text("Stop") }
                        OutlinedButton({ vm.bleSleep() }) { Text("Sleep") }
                    }
                }
            }
        }

        // ---- Wi-Fi ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Camera Wi-Fi", style = MaterialTheme.typography.titleMedium)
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (network == null) Button({ vm.connectWifi(ssid.trim(), password, mac) }, enabled = ssid.isNotBlank()) { Text("Connect") }
                    else OutlinedButton({ vm.disconnectWifi() }) { Text("Disconnect") }
                    OutlinedButton({ vm.wakeOverWifi(mac) }) { Text("Wake (Wi-Fi)") }
                    if (network != null) OutlinedButton({ vm.sleepCamera() }) { Text("Sleep") }
                }
                if (network != null) {
                    HorizontalDivider()
                    Text("First time only: enter the PIN shown on the camera.")
                    OutlinedTextField(
                        pin, { pin = it.filter(Char::isDigit).take(4) }, Modifier.fillMaxWidth(),
                        label = { Text("Pairing PIN") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    Button({ vm.pair(pin) }, enabled = pin.length == 4) { Text("Pair") }
                }
                status?.let { s ->
                    HorizontalDivider()
                    Text("Recording: ${if (s.recording) "yes" else "no"}")
                    s.batteryLevel?.let { Text("Battery: ${if (it == 4) "charging" else "$it / 3"}") }
                    s.videoSecondsLeft?.let { Text("Video time left: ${it / 60} min") }
                }
            }
        }

        // ---- Log ----
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Log", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            // Copies the whole log, oldest line first.
            OutlinedButton(
                { clipboard.setText(AnnotatedString(log.joinToString("\n"))) },
                enabled = log.isNotEmpty(),
            ) { Text("Copy log") }
        }
        // Long-press to select part of it.
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                log.asReversed().take(60).forEach {
                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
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
