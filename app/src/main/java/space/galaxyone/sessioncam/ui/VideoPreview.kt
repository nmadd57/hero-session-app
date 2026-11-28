package space.galaxyone.sessioncam.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import space.galaxyone.sessioncam.api.GoProApi

/** Plays a video straight off the camera's SD card over HTTP, without saving it. */
@Composable
fun VideoPreview(vm: CameraViewModel, item: GoProApi.MediaItem, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val layout = remember { VLCVideoLayout(context).apply { keepScreenOn = true } }
    val libVlc = remember { LibVLC(context, arrayListOf("--network-caching=1000")) }
    val player = remember { MediaPlayer(libVlc) }

    var url by remember { mutableStateOf(item.previewUrl) }
    var playing by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var position by remember { mutableStateOf(0L) }
    var length by remember { mutableStateOf(0L) }
    var seekTo by remember { mutableStateOf<Float?>(null) } // set while the slider is being dragged

    fun start() {
        ended = false
        failed = false
        position = 0L
        val media = Media(libVlc, Uri.parse(url))
        player.setMedia(media)
        media.release()
        player.play()
    }

    BackHandler(onBack = onClose)

    DisposableEffect(Unit) {
        player.attachViews(layout, null, false, false)
        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> playing = true
                MediaPlayer.Event.Paused, MediaPlayer.Event.Stopped -> playing = false
                MediaPlayer.Event.TimeChanged -> position = event.timeChanged
                MediaPlayer.Event.LengthChanged -> length = event.lengthChanged
                MediaPlayer.Event.EndReached -> { playing = false; ended = true }
                MediaPlayer.Event.EncounteredError -> {
                    playing = false
                    if (url != item.url) {
                        vm.log("Playback: no low-res copy of ${item.name}, trying the full file")
                        url = item.url
                        start()
                    } else {
                        failed = true
                        vm.log("Playback: couldn't play ${item.name}")
                    }
                }
            }
            Unit
        }
        start()

        onDispose {
            player.setEventListener(null)
            player.stop()
            player.detachViews()
            player.release()
            libVlc.release()
        }
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(item.name, style = MaterialTheme.typography.titleMedium)
        }
        AndroidView(factory = { layout }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton({
                when {
                    ended || failed -> start()
                    playing -> player.pause()
                    else -> player.play()
                }
            }) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play")
            }
            Slider(
                value = seekTo ?: if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f,
                onValueChange = { seekTo = it },
                onValueChangeFinished = {
                    seekTo?.let { player.setTime((it * length).toLong()) }
                    seekTo = null
                },
                enabled = length > 0 && !ended && !failed,
                modifier = Modifier.weight(1f),
            )
            Text("${clock(position)} / ${clock(length)}", style = MaterialTheme.typography.bodySmall)
        }
        if (failed) Text("Couldn't play this video. Check the camera is still connected.", Modifier.padding(16.dp))
    }
}

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1_000 % 60)
