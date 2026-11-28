package space.galaxyone.sessioncam

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import space.galaxyone.sessioncam.ui.AppTheme
import space.galaxyone.sessioncam.ui.CameraScreen
import space.galaxyone.sessioncam.ui.CamerasScreen
import space.galaxyone.sessioncam.ui.ConnectScreen
import space.galaxyone.sessioncam.ui.LiveScreen
import space.galaxyone.sessioncam.ui.MediaScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { App() } }
    }
}

private val runtimePermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= 31)
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

@Composable
private fun App(vm: CameraViewModel = viewModel()) {
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted.values.any { !it }) vm.log("Bluetooth permission denied — BLE features disabled")
        vm.onAppReady()
    }
    LaunchedEffect(Unit) { permissionLauncher.launch(runtimePermissions) }

    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("SessionCam", style = MaterialTheme.typography.titleLarge)
                Text(
                    "HERO4 Session", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.PhotoCamera, null) }, label = { Text("Cameras") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Wifi, null) }, label = { Text("Connect") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Videocam, null) }, label = { Text("Live") })
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.PhotoLibrary, null) }, label = { Text("Media") })
                NavigationBarItem(tab == 4, { tab = 4 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        }
    ) { padding ->
        val m = Modifier.padding(padding)
        when (tab) {
            0 -> CamerasScreen(vm, onAddCamera = { tab = 1 }, m)
            1 -> ConnectScreen(vm, m)
            2 -> LiveScreen(vm, m)
            3 -> MediaScreen(vm, m)
            else -> CameraScreen(vm, m)
        }
    }
}

