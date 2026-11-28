package space.galaxyone.sessioncam.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.GoProApi

@Composable
fun MediaScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    val network by vm.wifi.network.collectAsState()
    val media by vm.media.collectAsState()
    val downloads by vm.downloads.collectAsState()

    if (network == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Connect to the camera's Wi-Fi on the Connect tab first.")
        }
        return
    }
    var playing by remember { mutableStateOf<GoProApi.MediaItem?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { vm.refreshMedia() }

    val video = playing
    if (video != null) {
        VideoPreview(vm, video, onClose = { playing = null }, modifier)
        return
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${media.size} files", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button({ vm.refreshMedia() }) { Text("Refresh") }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            items(media, key = { it.folder + "/" + it.name }) { item ->
                MediaRow(vm, item, downloads[item.name], onPlay = { playing = item })
            }
        }
    }
}

@Composable
private fun MediaRow(vm: CameraViewModel, item: GoProApi.MediaItem, progress: Float?, onPlay: () -> Unit) {
    val thumb by produceState<Bitmap?>(null, item) { value = vm.api.thumbnail(item) }
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = item.isVideo, onClickLabel = "Play", onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            thumb?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (item.isVideo) Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center).size(32.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge)
            Text("%.1f MB".format(item.sizeBytes / 1_048_576.0), style = MaterialTheme.typography.bodySmall)
            if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        if (progress == null) {
            IconButton({ vm.download(item) }) { Icon(Icons.Default.Download, "Download") }
        } else {
            Box(Modifier.width(48.dp))
        }
    }
}
