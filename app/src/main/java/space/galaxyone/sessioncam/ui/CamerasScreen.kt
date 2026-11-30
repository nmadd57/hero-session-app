package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.SavedCamera

/** The saved cameras. [onAddCamera] takes the user to the Connect screen. */
@Composable
fun CamerasScreen(vm: CameraViewModel, onAddCamera: () -> Unit, modifier: Modifier = Modifier) {
    val cameras by vm.cameras.collectAsState()
    val activeId by vm.activeId.collectAsState()
    val connecting by vm.connecting.collectAsState()
    val autoConnect by vm.autoConnect.collectAsState()
    val log by vm.log.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (cameras.isEmpty()) Text("No cameras saved yet.")
        val locating by vm.locating.collectAsState()
        cameras.forEach { camera ->
            val active = camera.id == activeId
            Panel(camera.name) {
                Text(
                    if (active) "Connected" else camera.ssid,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (active) AppOutlinedButton({ vm.disconnect() }) { Text("Disconnect") }
                    else AppButton({ vm.connect(camera.id) }, enabled = !connecting) { Text("Connect") }
                    AppOutlinedButton({ editing = camera.id }) { Text("Edit") }
                }
                if (active) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Locate: beep to find the camera", Modifier.weight(1f))
                        Switch(locating, { vm.setLocate(it) })
                    }
                }
            }
        }
        // The latest log line shows how a connection is going; the full log is on the Connect screen.
        if (connecting) Text(log.lastOrNull() ?: "Connecting…", style = MaterialTheme.typography.bodySmall)

        AppButton(onAddCamera, Modifier.fillMaxWidth()) { Text("Add camera") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Connect to the last camera when the app opens", Modifier.weight(1f))
            Switch(autoConnect, { vm.setAutoConnect(it) })
        }
    }

    cameras.firstOrNull { it.id == editing }?.let { EditCameraDialog(vm, it) { editing = null } }
}

@Composable
private fun EditCameraDialog(vm: CameraViewModel, camera: SavedCamera, onClose: () -> Unit) {
    var name by remember { mutableStateOf(camera.name) }
    var showPassword by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (removing) "Remove ${camera.name}?" else "Edit camera") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (removing) {
                    Text("Note the Wi-Fi password first if you may need it. The phone stays paired over Bluetooth until you forget it in Android's settings.")
                } else {
                    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                }
                Text("Network: ${camera.ssid}")
                Text("Password: ${if (showPassword) camera.password else "••••••••"}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppOutlinedButton({ showPassword = !showPassword }) { Text(if (showPassword) "Hide" else "Show") }
                    AppOutlinedButton({ clipboard.setText(AnnotatedString(camera.password)) }) { Text("Copy") }
                }
                if (showPassword && camera.fallbackPasswords.isNotEmpty()) {
                    Text("Also kept: ${camera.fallbackPasswords.joinToString()}", style = MaterialTheme.typography.bodySmall)
                }
                if (!removing) TextButton({ removing = true }) { Text("Remove this camera") }
            }
        },
        confirmButton = {
            TextButton({
                if (removing) vm.remove(camera.id) else vm.rename(camera.id, name)
                onClose()
            }) { Text(if (removing) "Remove" else "Save") }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel") } },
    )
}
