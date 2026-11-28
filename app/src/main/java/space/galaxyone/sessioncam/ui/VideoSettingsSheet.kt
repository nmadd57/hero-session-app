package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.VideoSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSettingsSheet(vm: CameraViewModel, onClose: () -> Unit) {
    val schema by vm.videoSettings.collectAsState()
    val status by vm.status.collectAsState()
    val busy by vm.settingBusy.collectAsState()
    LaunchedEffect(Unit) { vm.loadVideoSettings() }

    ModalBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Camera settings", style = MaterialTheme.typography.titleLarge)
            val settings = schema
            val current = status?.settings.orEmpty()
            val recording = status?.recording == true
            if (recording) Text("Stop recording to change settings.")
            if (settings == null || current.isEmpty()) {
                Text("Reading settings from the camera…")
                OutlinedButton({ vm.loadVideoSettings() }) { Text("Try again") }
            } else {
                settings.settings.forEach { setting ->
                    val options = settings.allowed(setting, current)
                    // A setting with nothing allowed doesn't apply right now (e.g. looping interval).
                    if (options.isNotEmpty()) {
                        SettingRow(setting, options, current[setting.id], enabled = !busy && !recording) {
                            vm.applySetting(setting, it)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(
    setting: VideoSettings.Setting,
    options: List<VideoSettings.Option>,
    value: Int?,
    enabled: Boolean,
    onSelect: (VideoSettings.Option) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(setting.name, Modifier.weight(1f))
        Box {
            OutlinedButton({ open = true }, enabled = enabled) {
                Text(setting.options.firstOrNull { it.value == value }?.label ?: "—")
            }
            DropdownMenu(open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(option.label) }, onClick = { open = false; onSelect(option) })
                }
            }
        }
    }
}
