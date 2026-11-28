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

        Group("Actions", "Clock, locate, power") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("What these do", Modifier.weight(1f))
                InfoButton("Actions", Help.ACTIONS)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppOutlinedButton({ vm.syncClock() }) { Text("Set clock from phone") }
                AppOutlinedButton({ vm.locate(true) }) { Text("Locate: start beeping") }
                AppOutlinedButton({ vm.locate(false) }) { Text("Stop locating") }
                AppOutlinedButton({ vm.sleepCamera() }) { Text("Power off camera") }
            }
        }

        WifiSection(vm)
    }
}

@Composable
private fun WifiSection(vm: CameraViewModel) {
    var name by remember { mutableStateOf(vm.activeSsid) }
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var confirming by remember { mutableStateOf(false) }

    val problem = when {
        !GoProApi.isValidWifiName(name) -> "Name: 8–32 letters, digits, - _ or @"
        !GoProApi.isValidWifiPassword(password) -> "Password: 8–32 letters, digits, - _ or @, and not goprohero"
        password != repeat -> "The passwords don't match"
        else -> null
    }

    Group("Camera Wi-Fi", "Change the network name and password") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Before you change it", Modifier.weight(1f))
            InfoButton("Changing the Wi-Fi", Help.CHANGE_WIFI)
        }
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Network name") }, singleLine = true)
        PasswordField("New password", password) { password = it }
        PasswordField("Repeat new password", repeat) { repeat = it }
        if (password.isNotEmpty() && problem != null) Text(problem, color = MaterialTheme.colorScheme.error)
        AppButton({ confirming = true }, enabled = problem == null) { Text("Change Wi-Fi") }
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

@Composable
private fun PasswordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    )
}
