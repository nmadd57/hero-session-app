package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.GoProApi

// Setup setting ids. Wireless mode is left out on purpose: changing it would cut this connection.
private val GENERAL = listOf(52, 53, 55, 56, 57) // orientation, default mode, LED, beeps, video format
private val PREVIEW = listOf(62, 64)             // preview stream bit rate and window size

/** General camera settings, as opposed to the per-mode ones on the Live tab. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    val network by vm.wifi.network.collectAsState()
    val schema by vm.schema.collectAsState()
    val status by vm.status.collectAsState()

    if (network == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Connect to the camera's Wi-Fi on the Connect tab first.")
        }
        return
    }
    LaunchedEffect(network) { vm.loadSchema() }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val loaded = schema
        if (loaded == null || status == null) {
            Text("Reading settings from the camera…")
            AppOutlinedButton({ vm.loadSchema() }) { Text("Try again") }
        } else {
            Group("General", "Orientation, lights, sound, video format", initiallyOpen = true) {
                SettingsList(vm, loaded, loaded.settings("setup", GENERAL))
            }
            Group("Live preview stream", "Quality of the picture sent to the phone") {
                SettingsList(vm, loaded, loaded.settings("setup", PREVIEW))
            }
        }

        var shuttingDown by remember { mutableStateOf(false) }
        Group("Actions", "Clock, locate, power, moments") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What these do", Modifier.weight(1f))
                InfoButton("Actions", Help.ACTIONS)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppOutlinedButton({ vm.syncClock() }) { Text("Set clock from phone") }
                AppOutlinedButton({ vm.locate(true) }) { Text("Locate: start beeping") }
                AppOutlinedButton({ vm.locate(false) }) { Text("Stop locating") }
                AppOutlinedButton({ vm.sleepCamera() }) { Text("Sleep") }
                AppOutlinedButton({ shuttingDown = true }) { Text("Shutdown camera") }
                AppOutlinedButton({ vm.tagMoment() }) { Text("Tag this moment") }
                AppOutlinedButton({ vm.tagMomentPlayback() }) { Text("Tag moment (during playback)") }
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

        WifiSection(vm)
        NetworkSection(vm)
        DangerZoneSection(vm)
        DebugConsoleSection(vm)
    }
}

@Composable
private fun DangerZoneSection(vm: CameraViewModel) {
    var resetting by remember { mutableStateOf(false) }
    var resetTyped by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var deleteTyped by remember { mutableStateOf("") }

    Group("Danger zone", "Factory reset, delete everything") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("What these do", Modifier.weight(1f))
            InfoButton("Danger zone", Help.DANGER_ZONE)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton({ resetting = true }) { Text("Factory reset") }
            AppOutlinedButton({ deleting = true }) { Text("Delete all photos and videos") }
        }
    }

    if (resetting) {
        AlertDialog(
            onDismissRequest = { resetting = false; resetTyped = "" },
            title = { Text("Factory reset the camera?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Erases the camera's settings and its Wi-Fi name and password, back to default. " +
                            "It does not delete photos or videos. This cannot be undone."
                    )
                    OutlinedTextField(
                        resetTyped, { resetTyped = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Type RESET to confirm") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    { resetting = false; resetTyped = ""; vm.factoryReset() },
                    enabled = resetTyped == "RESET",
                ) { Text("Factory reset") }
            },
            dismissButton = { TextButton({ resetting = false; resetTyped = "" }) { Text("Cancel") } },
        )
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false; deleteTyped = "" },
            title = { Text("Delete everything on the SD card?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Permanently erases every photo and video on the camera. This cannot be undone.")
                    OutlinedTextField(
                        deleteTyped, { deleteTyped = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text("Type DELETE to confirm") },
                    )
                }
            },
            confirmButton = {
                TextButton(
                    { deleting = false; deleteTyped = ""; vm.deleteAllMedia() },
                    enabled = deleteTyped == "DELETE",
                ) { Text("Delete all", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = false; deleteTyped = "" }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun DebugConsoleSection(vm: CameraViewModel) {
    var path by remember { mutableStateOf("/gp/gpControl/status") }
    val response by vm.debugResponse.collectAsState()

    Group("Debug console", "Send any path straight to the camera") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("What this does", Modifier.weight(1f))
            InfoButton("Debug console", Help.DEBUG_CONSOLE)
        }
        OutlinedTextField(path, { path = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Path") })
        AppOutlinedButton({ vm.sendDebugCommand(path) }) { Text("Send") }
        if (response.isNotEmpty()) {
            Text(
                response.take(4000),
                Modifier.fillMaxWidth().padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun WifiSection(vm: CameraViewModel) {
    var name by remember { mutableStateOf(vm.activeSsid) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }
    var rotating by remember { mutableStateOf(false) }
    val securing by vm.securing.collectAsState()

    val problem = when {
        !GoProApi.isValidWifiName(name) -> "Name: 8–32 letters, digits, - _ or @"
        !GoProApi.isValidWifiPassword(password) -> "Password: 8–32 letters, digits, - _ or @, and not goprohero"
        password != repeat -> "The passwords don't match"
        else -> null
    }

    Group("Camera Wi-Fi", "Change the network name and password") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Random password", Modifier.weight(1f))
            InfoButton("Random password", Help.ROTATE_PASSWORD)
        }
        AppButton({ rotating = true }, enabled = !securing) {
            Text(if (securing) "Changing the password…" else "Replace with a random password")
        }
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Before you change it", Modifier.weight(1f))
            InfoButton("Changing the Wi-Fi", Help.CHANGE_WIFI)
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Network name") }, singleLine = true)
        PasswordField("New password", password) { password = it }
        PasswordField("Repeat new password", repeat) { repeat = it }
        if (password.isNotEmpty() && problem != null) Text(problem, color = MaterialTheme.colorScheme.error)
        AppButton({ confirming = true }, enabled = problem == null && !securing) { Text("Change Wi-Fi") }
    }

    if (rotating) {
        AlertDialog(
            onDismissRequest = { rotating = false },
            title = { Text("Replace the Wi-Fi password?") },
            text = {
                Text(
                    "The app makes a new random password, checks it over Bluetooth and reconnects with it. " +
                        "Anything else that uses the old password will need the new one, shown under Cameras → Edit."
                )
            },
            confirmButton = {
                TextButton({
                    rotating = false
                    vm.rotatePassword()
                }) { Text("Replace") }
            },
            dismissButton = { TextButton({ rotating = false }) { Text("Cancel") } },
        )
    }

    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Change the camera's Wi-Fi?") },
            text = {
                Text(
                    "The app will disconnect and remember the new details. Turn the camera's wireless off and on, " +
                        "then connect again.\n\nIf you're locked out: with the camera off, hold Info/Wireless for " +
                        "about 8 seconds and choose Yes. The password goes back to goprohero."
                )
            },
            confirmButton = {
                TextButton({
                    confirming = false
                    vm.changeWifi(name, password)
                    password = ""
                    repeat = ""
                }) { Text("Change") }
            },
            dismissButton = { TextButton({ confirming = false }) { Text("Cancel") } },
        )
    }
}

/** Asking the camera to join an ordinary Wi-Fi network instead of waiting for the phone. */
@Composable
private fun NetworkSection(vm: CameraViewModel) {
    val networks by vm.networks.collectAsState()
    val scanning by vm.scanning.collectAsState()
    var chosen by remember { mutableStateOf<GoProApi.WifiNetwork?>(null) }
    var password by remember { mutableStateOf("") }

    Group("Join a Wi-Fi network", "Experimental. The app itself connects to the camera directly") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Before you try it", Modifier.weight(1f))
            InfoButton("Joining a network", Help.JOIN_NETWORK)
        }
        AppButton({ vm.scanNetworks() }, enabled = !scanning) {
            Text(if (scanning) "Scanning…" else "Scan from the camera")
        }
        networks.forEach { network ->
            AppOutlinedButton({ chosen = network; password = "" }, Modifier.fillMaxWidth()) {
                Text("${network.ssid}  ·  ${if (network.isOpen) "open" else "password"}")
            }
        }
        Text("The result appears in the log on the Connect tab.", style = MaterialTheme.typography.bodySmall)
    }

    chosen?.let { network ->
        AlertDialog(
            onDismissRequest = { chosen = null },
            title = { Text("Send the camera to ${network.ssid}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "The camera may leave its own network, which disconnects the app. To get it back, turn " +
                            "the camera's wireless off and on. A wireless reset also restores it."
                    )
                    if (!network.isOpen) PasswordField("Password for ${network.ssid}", password) { password = it }
                }
            },
            confirmButton = {
                TextButton(
                    {
                        vm.joinNetwork(network, password)
                        chosen = null
                        password = ""
                    },
                    enabled = network.isOpen || password.length >= 8,
                ) { Text("Join") }
            },
            dismissButton = { TextButton({ chosen = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}
