package space.galaxyone.sessioncam.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.CaptureMode
import space.galaxyone.sessioncam.stream.PreviewRelay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    val network by vm.wifi.network.collectAsState()
    val status by vm.status.collectAsState()

    if (network == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Connect to the camera's Wi-Fi on the Connect tab first.")
        }
        return
    }

    LaunchedEffect(network) { vm.loadSchema() }
    val schema by vm.schema.collectAsState()
    val busy by vm.settingBusy.collectAsState()

    Column(modifier.fillMaxSize()) {
        PreviewPlayer(vm, Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val recording = status?.recording == true
            val mode = status?.let { CaptureMode.from(it) }
            AppButton(
                onClick = { vm.shutter(!recording) },
                modifier = Modifier.fillMaxWidth(),
                // Filled with the text color while recording, so "Stop" looks different from "Record".
                colors = if (recording) ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface,
                ) else ButtonDefaults.buttonColors(),
            ) {
                Text(
                    when {
                        recording -> "Stop"
                        mode == CaptureMode.PHOTO || mode == CaptureMode.BURST -> "Shoot"
                        else -> "Record"
                    }
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Moments", Modifier.weight(1f))
                InfoButton("Moments", Help.MOMENTS)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppOutlinedButton({ vm.tagMoment() }) { Text("Tag this moment") }
                AppOutlinedButton({ vm.tagMomentPlayback() }) { Text("Tag moment (during playback)") }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mode", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                InfoButton("Capture modes", Help.modes)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptureMode.entries.forEach { m ->
                    FilterChip(
                        selected = mode == m,
                        onClick = { vm.setCaptureMode(m) },
                        enabled = !busy && !recording,
                        label = { Text(m.label) },
                    )
                }
            }

            val loaded = schema
            if (loaded != null && mode != null) {
                Text("${mode.label} settings", style = MaterialTheme.typography.titleMedium)
                if (recording) Text("Stop recording to change settings.")
                SettingsList(vm, loaded, loaded.captureSettings(mode.section))
            }

            Text(
                "Preview is low-res and lags ~1 s; that's the camera, not the app.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/** PreviewRelay forwards the camera's MPEG-TS stream to libVLC on localhost. */
@Composable
private fun PreviewPlayer(vm: CameraViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val layout = remember { VLCVideoLayout(context).apply { keepScreenOn = true } }

    DisposableEffect(layout) {
        val libVlc = LibVLC(context, arrayListOf("--network-caching=300"))
        val player = MediaPlayer(libVlc)
        player.attachViews(layout, null, false, false)
        var videoShown = false
        player.setEventListener { event ->
            if (event.type == MediaPlayer.Event.Vout && event.voutCount > 0 && !videoShown) {
                videoShown = true
                vm.log("Player: video output started")
            }
            if (event.type == MediaPlayer.Event.EncounteredError) vm.log("Player: playback error")
        }
        val media = Media(libVlc, Uri.parse("udp://@127.0.0.1:${PreviewRelay.PLAYER_PORT}")).apply {
            setHWDecoderEnabled(true, false)
            addOption(":network-caching=300")
            addOption(":demux=ts")
        }
        player.setMedia(media)
        media.release()
        player.play()          // start listening before asking the camera to stream
        vm.startPreview()

        onDispose {
            vm.stopPreview()
            player.setEventListener(null)
            player.stop()
            player.detachViews()
            player.release()
            libVlc.release()
        }
    }

    AndroidView(factory = { layout }, modifier = modifier)
}
