package space.galaxyone.sessioncam.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import space.galaxyone.sessioncam.CameraViewModel
import space.galaxyone.sessioncam.api.GoProApi
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun MediaScreen(vm: CameraViewModel, modifier: Modifier = Modifier) {
    val network by vm.wifi.network.collectAsState()
    val media by vm.media.collectAsState()
    val downloads by vm.downloads.collectAsState()
    val selected by vm.selectedMedia.collectAsState()
    val downloaded by vm.downloaded.collectAsState()
    val metadata by vm.metadata.collectAsState()

    if (network == null) {
        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("Connect to the camera's Wi-Fi on the Connect tab first.")
        }
        return
    }
    var playing by remember { mutableStateOf<GoProApi.MediaItem?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) { vm.refreshMedia() }

    val video = playing
    if (video != null) {
        VideoPreview(vm, video, onClose = { playing = null }, modifier)
        return
    }

    // The progress notification needs permission on Android 13+. Ask once, and download either way.
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun startDownload(item: GoProApi.MediaItem) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.download(item)
    }

    fun key(item: GoProApi.MediaItem) = "${item.folder}/${item.name}"

    Column(modifier.fillMaxSize()) {
        if (selected.isEmpty()) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${media.size} files", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AppButton({ vm.refreshMedia() }) { Text("Refresh") }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton({ deleting = true }) { Icon(Icons.Default.Delete, "Delete selected") }
                IconButton({ vm.clearMediaSelection() }) { Icon(Icons.Default.Close, "Cancel selection") }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            media.groupBy { it.folder }.forEach { (folder, items) ->
                item(key = "folder-$folder") {
                    Text(
                        folder, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(items, key = { key(it) }) { item ->
                    MediaRow(
                        vm, item, downloads[item.name],
                        saved = item.downloadName in downloaded || item.name in downloaded,
                        selected = key(item) in selected,
                        selecting = selected.isNotEmpty(),
                        onPlay = { playing = item },
                        onToggleSelect = { vm.toggleMediaSelected(item) },
                        onInfo = { vm.loadMetadata(item) },
                        onDownload = { startDownload(it) },
                    )
                }
            }
        }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${selected.size} file(s)?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                TextButton({ deleting = false; vm.deleteSelectedMedia() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    }

    if (metadata != null) {
        AlertDialog(
            onDismissRequest = { vm.clearMetadata() },
            title = { Text("Metadata") },
            text = {
                SelectionContainer {
                    Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                        Text(prettyJson(metadata!!), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = { TextButton({ vm.clearMetadata() }) { Text("Close") } },
        )
    }
}

/** In the phone's language and region, for example "Nov 30, 2026, 9:05 PM". */
private val DATE_AND_TIME = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

private fun prettyJson(raw: String) = runCatching { JSONObject(raw).toString(2) }.getOrDefault(raw)

@Composable
private fun MediaRow(
    vm: CameraViewModel,
    item: GoProApi.MediaItem,
    progress: Float?,
    saved: Boolean,
    selected: Boolean,
    selecting: Boolean,
    onPlay: () -> Unit,
    onToggleSelect: () -> Unit,
    onInfo: () -> Unit,
    onDownload: (GoProApi.MediaItem) -> Unit,
) {
    val thumb by produceState<Bitmap?>(null, item) { value = vm.api.thumbnail(item) }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(
                onClick = { if (selecting) onToggleSelect() else if (item.isVideo) onPlay() },
                onLongClick = onToggleSelect,
                onClickLabel = if (item.isVideo) "Play" else "Select",
                onLongClickLabel = "Select",
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            thumb?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (item.isVideo && !selecting) {
                Icon(Icons.Default.PlayArrow, null, Modifier.align(Alignment.Center).size(32.dp), tint = Color.White)
            }
            if (selecting) {
                Icon(
                    if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
                    Modifier.align(Alignment.Center).size(28.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge)
            item.takenAt?.let { Text(DATE_AND_TIME.format(it), style = MaterialTheme.typography.bodySmall) }
            Text("%.1f MB".format(item.sizeBytes / 1_048_576.0), style = MaterialTheme.typography.bodySmall)
            if (saved && progress == null) {
                Text(
                    "✓ Downloaded to this device",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
            }
            if (progress != null) {
                val waiting = progress < 0f
                Text(
                    if (waiting) "Waiting…" else "Downloading ${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                )
                LinearProgressIndicator(
                    progress = { progress.coerceAtLeast(0f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
        }
        if (!selecting) {
            IconButton(onInfo) { Icon(Icons.Default.Info, "Metadata") }
            if (progress == null) {
                IconButton({ onDownload(item) }) { Icon(
                        if (saved) Icons.Default.DownloadDone else Icons.Default.Download,
                        if (saved) "Download again" else "Download",
                    ) }
            } else {
                Box(Modifier.width(48.dp))
            }
        }
    }
}
