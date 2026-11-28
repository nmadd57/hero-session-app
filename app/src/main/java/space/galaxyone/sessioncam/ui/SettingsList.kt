package space.galaxyone.sessioncam.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.CameraSchema

/** One row with a drop-down for each setting that applies right now. */
@Composable
fun SettingsList(vm: CameraViewModel, schema: CameraSchema, settings: List<CameraSchema.Setting>) {
    val status by vm.status.collectAsState()
    val busy by vm.settingBusy.collectAsState()
    val current = status?.settings.orEmpty()
    val enabled = !busy && status?.recording != true

    settings.forEach { setting ->
        val options = schema.allowed(setting, current)
        // A setting with nothing allowed doesn't apply right now (e.g. burst rate in time lapse).
        if (current.containsKey(setting.id) && options.isNotEmpty()) {
            SettingRow(setting, options, current[setting.id], enabled) { vm.applySetting(setting, it) }
        }
    }
}

@Composable
private fun SettingRow(
    setting: CameraSchema.Setting,
    options: List<CameraSchema.Option>,
    value: Int?,
    enabled: Boolean,
    onSelect: (CameraSchema.Option) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(setting.name, Modifier.weight(1f, fill = false))
            Help.setting(setting.id)?.let { InfoButton(setting.name, it) }
        }
        Box {
            AppOutlinedButton({ open = true }, enabled = enabled) {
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
