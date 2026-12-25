package com.lifemobilecenter.lifeplaylist.ui.downloads

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifemobilecenter.lifeplaylist.AppContainer
import com.lifemobilecenter.lifeplaylist.core.Formats
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import com.lifemobilecenter.lifeplaylist.data.DownloadStatus
import com.lifemobilecenter.lifeplaylist.ui.components.ConfirmDialog
import com.lifemobilecenter.lifeplaylist.ui.components.EmptyState
import com.lifemobilecenter.lifeplaylist.ui.components.Thumbnail
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class DownloadsViewModel(private val c: AppContainer) : ViewModel() {
    private val dao = c.database.downloads()
    val active = dao.observeActive().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history = dao.observeHistory().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    fun pause(id: Long) { viewModelScope.launch { c.engine.pause(id) } }
    fun resume(id: Long) { viewModelScope.launch { c.engine.resume(id) } }
    fun cancel(id: Long) { viewModelScope.launch { c.engine.cancel(id) } }
    fun pauseAll() { viewModelScope.launch { c.engine.pauseAll() } }
    fun resumeAll() { viewModelScope.launch { c.engine.resumeAll() } }
    fun clearHistory() { viewModelScope.launch { dao.clearHistory() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(openPlayer: (Long) -> Unit, openPlaylists: () -> Unit) {
    val vm = appViewModel { DownloadsViewModel(it) }
    val active by vm.active.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var cancelling by remember { mutableStateOf<DownloadEntity?>(null) }
    var clearing by remember { mutableStateOf(false) }

    cancelling?.let { d ->
        ConfirmDialog("Cancel this download?", "The part of \"${d.title}\" that's already downloaded will be deleted.", "Cancel download", { cancelling = null }) { vm.cancel(d.id) }
    }
    if (clearing) ConfirmDialog("Clear download history?", "Your saved files stay in My Downloads.", "Clear history", { clearing = false }, vm::clearHistory)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Download Manager") },
                actions = {
                    val list = active.orEmpty()
                    if (tab == 0 && list.isNotEmpty()) {
                        if (list.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED })
                            TextButton(onClick = vm::pauseAll) { Text("Pause all") }
                        else TextButton(onClick = vm::resumeAll) { Text("Resume all") }
                    }
                    if (tab == 1 && !history.isNullOrEmpty()) TextButton(onClick = { clearing = true }) { Text("Clear") }
                },
            )
        },
    ) { inner ->
        Column(Modifier.fillMaxSize().padding(inner)) {
            PrimaryTabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Active") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("History") })
            }
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tab == 0) {
                    val list = active.orEmpty()
                    if (settings.wifiOnly && list.isNotEmpty() && list.none { it.status == DownloadStatus.RUNNING } && list.any { it.status == DownloadStatus.QUEUED })
                        item { Text("Waiting for Wi-Fi. You can allow mobile data in Settings.", style = MaterialTheme.typography.bodySmall) }
                    items(list, key = { it.id }) { d ->
                        ActiveCard(d, { vm.pause(d.id) }, { vm.resume(d.id) }, { cancelling = d }, Modifier.animateItem())
                    }
                    if (active != null && list.isEmpty()) item {
                        EmptyState(Icons.Rounded.Download, "Nothing downloading", "Open a playlist, select files and tap Download.") {
                            Button(onClick = openPlaylists) { Text("Open playlists") }
                        }
                    }
                } else {
                    items(history.orEmpty(), key = { it.id }) { d -> HistoryRow(d) { if (d.uri != null) openPlayer(d.id) } }
                    if (history != null && history!!.isEmpty()) item {
                        EmptyState(Icons.Rounded.History, "No history", "Finished downloads are listed here.")
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveCard(d: DownloadEntity, onPause: () -> Unit, onResume: () -> Unit, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val total = d.totalBytes ?: 0
    val target = if (total > 0) (d.downloadedBytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    val progress by animateFloatAsState(target, label = "progress")
    val failed = d.status == DownloadStatus.FAILED
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(d.thumbnailUrl, null, Modifier.width(84.dp).aspectRatio(16f / 9f), audio = d.isAudio)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(d.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(d.quality, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (d.status) {
                    DownloadStatus.RUNNING, DownloadStatus.QUEUED -> IconButton(onClick = onPause) { Icon(Icons.Rounded.Pause, "Pause") }
                    DownloadStatus.PAUSED -> IconButton(onClick = onResume) { Icon(Icons.Rounded.PlayArrow, "Resume") }
                    else -> IconButton(onClick = onResume) { Icon(Icons.Rounded.Refresh, "Try again") }
                }
                IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Cancel download") }
            }
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (d.status == DownloadStatus.RUNNING && total == 0L) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        when {
                            d.message != null -> d.message
                            d.status == DownloadStatus.QUEUED -> "Waiting"
                            d.status == DownloadStatus.PAUSED -> "Paused"
                            d.bytesPerSec > 0 -> listOfNotNull("${Formats.bytes(d.bytesPerSec)}/s", Formats.eta(total - d.downloadedBytes, d.bytesPerSec)).joinToString(" · ")
                            total > 0 && d.downloadedBytes >= total -> "Saving…"
                            else -> "Connecting…"
                        },
                        Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!failed) Text(
                        if (total > 0) "${(target * 100).toInt()}% of ${Formats.bytes(total)}" else Formats.bytes(d.downloadedBytes),
                        Modifier.padding(start = 12.dp), style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(d: DownloadEntity, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = d.uri != null, onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Thumbnail(d.thumbnailUrl ?: d.uri?.takeIf { !d.isAudio }, null, Modifier.width(84.dp).aspectRatio(16f / 9f), audio = d.isAudio)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(d.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = d.completedAt?.let { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it)) }
            Text(
                listOfNotNull(time, Formats.bytes(d.totalBytes), if (d.uri == null) "Deleted" else null).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
