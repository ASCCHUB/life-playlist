package com.lifemobilecenter.lifeplaylist.ui.playlists

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifemobilecenter.lifeplaylist.AppContainer
import com.lifemobilecenter.lifeplaylist.core.Formats
import com.lifemobilecenter.lifeplaylist.core.QualityChoice
import com.lifemobilecenter.lifeplaylist.core.SourceType
import com.lifemobilecenter.lifeplaylist.core.UserFacingException
import com.lifemobilecenter.lifeplaylist.core.VariantPicker
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import com.lifemobilecenter.lifeplaylist.data.DownloadStatus
import com.lifemobilecenter.lifeplaylist.data.ItemRow
import com.lifemobilecenter.lifeplaylist.data.PlaylistEntity
import com.lifemobilecenter.lifeplaylist.ui.components.LinkFileDialog
import com.lifemobilecenter.lifeplaylist.ui.components.Thumbnail
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import com.lifemobilecenter.lifeplaylist.ui.openLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUi(
    val selected: Set<String> = emptySet(),
    val refreshing: Boolean = false,
    val message: String? = null,
    val queued: Boolean = false,
    /** The YouTube video being linked to the person's own file. */
    val linking: ItemRow? = null,
    val linkBusy: Boolean = false,
    val linkError: String? = null,
)

class PlaylistDetailViewModel(private val c: AppContainer, private val id: String) : ViewModel() {
    val ui = MutableStateFlow(DetailUi())
    val playlist = c.playlists.playlist(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    /** Null while loading. */
    val rows = c.playlists.items(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    /** Finished if any copy is saved, otherwise the state of the latest download. */
    val statuses = c.playlists.downloadsFor(id).map { list ->
        list.groupBy { it.itemKey }.mapValues { (_, v) ->
            if (v.any { it.status == DownloadStatus.COMPLETED }) DownloadStatus.COMPLETED else v.maxBy { it.id }.status
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        viewModelScope.launch {
            c.playlists.markOpened(id)
            // YouTube information that was cleared after 30 days loads again when it's opened.
            val saved = c.database.playlists().get(id)
            if (saved != null && saved.source == SourceType.YOUTUBE && saved.itemCount == 0) refresh()
        }
    }

    fun toggle(key: String) = ui.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }
    fun select(keys: Set<String>) = ui.update { it.copy(selected = keys) }
    fun messageShown() = ui.update { it.copy(message = null, queued = false) }

    fun refresh() {
        if (ui.value.refreshing) return
        viewModelScope.launch {
            ui.update { it.copy(refreshing = true) }
            val error = attempt { c.playlists.refresh(id) }
            ui.update { it.copy(refreshing = false, message = error ?: "Playlist updated") }
        }
    }

    fun download(rows: List<ItemRow>, choice: QualityChoice) {
        val p = playlist.value ?: return
        viewModelScope.launch {
            val r = c.playlists.enqueue(p, rows, choice)
            val text = when {
                r.added == 0 && choice == QualityChoice.AUDIO -> "No new audio files to download."
                r.added == 0 -> "These are already downloaded or in the queue."
                r.skipped == 0 -> "${r.added} added to downloads"
                else -> "${r.added} added, ${r.skipped} skipped"
            }
            ui.update { it.copy(selected = emptySet(), message = text, queued = r.added > 0) }
        }
    }

    fun startLinking(row: ItemRow?) = ui.update { it.copy(linking = row, linkError = null, linkBusy = false) }

    fun link(url: String) {
        val row = ui.value.linking ?: return
        viewModelScope.launch {
            ui.update { it.copy(linkBusy = true, linkError = null) }
            val error = attempt { c.playlists.linkOwnFile(id, row.item.itemKey, c.playlists.checkFile(url)) }
            ui.update {
                if (error == null) it.copy(linkBusy = false, linking = null, message = "Your file is linked and ready to download")
                else it.copy(linkBusy = false, linkError = error)
            }
        }
    }

    fun unlink(row: ItemRow) { viewModelScope.launch { c.playlists.unlink(id, row.item.itemKey) } }
    fun removeLink(row: ItemRow) { viewModelScope.launch { c.playlists.removeOwnLink(row.item.itemKey) } }

    private suspend fun attempt(block: suspend () -> Unit): String? = try {
        block(); null
    } catch (e: CancellationException) {
        throw e
    } catch (e: UserFacingException) {
        e.message
    } catch (e: Exception) {
        "Something went wrong. Please try again."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistDetailScreen(id: String, onBack: () -> Unit, openDownloads: () -> Unit) {
    val vm = appViewModel(key = id) { PlaylistDetailViewModel(it, id) }
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val statuses by vm.statuses.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var sheet by remember { mutableStateOf(false) }
    // Downloads work either way; notifications are only offered.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LaunchedEffect(ui.message) {
        ui.message?.let {
            val queued = ui.queued
            val result = snackbar.showSnackbar(it, actionLabel = if (queued) "View" else null)
            vm.messageShown()
            if (result == SnackbarResult.ActionPerformed) openDownloads()
        }
    }

    val list = rows.orEmpty()
    val files = remember(list) { list.associate { it.item.itemKey to it.variantList } }
    val eligible = remember(files) { files.filterValues { it.isNotEmpty() }.keys }
    val chosen = list.filter { it.item.itemKey in ui.selected && it.item.itemKey in eligible }

    ui.linking?.let { row -> LinkFileDialog(row.item.title, ui.linkBusy, ui.linkError, { vm.startLinking(null) }, vm::link) }
    if (sheet) QualitySheet(chosen, settings, onDismiss = { sheet = false }) { choice ->
        sheet = false
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        vm.download(chosen, choice)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (chosen.isEmpty()) "Playlist" else "${chosen.size} selected") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    val p = playlist
                    if (p != null && p.source != SourceType.DIRECT) {
                        IconButton(onClick = { context.openLink(p.webUrl) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open on ${p.source.label}") }
                        IconButton(onClick = vm::refresh, enabled = !ui.refreshing) {
                            if (ui.refreshing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Rounded.Refresh, "Refresh")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (eligible.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    val all = chosen.size == eligible.size
                    TextButton(onClick = { vm.select(if (all) emptySet() else eligible) }) {
                        Text(if (all) "Clear" else "Select all (${eligible.size})")
                    }
                    Button(
                        onClick = { sheet = true }, enabled = chosen.isNotEmpty(),
                        modifier = Modifier.weight(1f).height(50.dp), shape = MaterialTheme.shapes.medium,
                    ) {
                        Icon(Icons.Rounded.Download, null, Modifier.size(20.dp))
                        Text("Download", Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
    ) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(bottom = 24.dp)) {
            playlist?.let { p -> item { Header(p, list.sumOf { it.item.durationSec ?: 0 }, eligible.size) } }
            if (rows == null || (ui.refreshing && list.isEmpty())) item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            items(list, key = { it.item.itemKey }) { row ->
                val key = row.item.itemKey
                VideoRow(
                    row, downloadable = key in eligible, selected = key in ui.selected, status = statuses[key],
                    onClick = { if (key in eligible) vm.toggle(key) else row.item.webUrl?.let { context.openLink(it) } },
                    onOpen = { row.item.webUrl?.let { context.openLink(it) } },
                    onLink = if (playlist?.source == SourceType.YOUTUBE && row.linkedVariants == null) ({ vm.startLinking(row) }) else null,
                    onUnlink = when {
                        row.linkedVariants != null -> ({ vm.unlink(row) })
                        playlist?.source == SourceType.DIRECT -> ({ vm.removeLink(row) })
                        else -> null
                    },
                )
            }
        }
    }
}

@Composable
private fun Header(p: PlaylistEntity, totalSec: Long, eligible: Int) {
    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (p.thumbnailUrl != null) Thumbnail(p.thumbnailUrl, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(p.title, style = MaterialTheme.typography.headlineSmall)
        if (p.owner.isNotBlank()) Text(p.owner, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            listOfNotNull(
                p.source.label, "${p.itemCount} ${if (p.itemCount == 1) "item" else "items"}",
                totalSec.takeIf { it > 0 }?.let(Formats::duration), p.license,
            ).joinToString(" · "),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (p.description.isNotBlank()) {
            var open by remember { mutableStateOf(false) }
            Text(
                p.description, Modifier.clickable { open = !open }, style = MaterialTheme.typography.bodySmall,
                maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            )
        }
        if (p.source == SourceType.YOUTUBE && p.itemCount > 0) Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
            Text(
                "Tap a video to watch it on YouTube. YouTube doesn't allow apps to download its videos. " +
                    "For videos you made, use the menu beside a video to link your original file." +
                    if (eligible > 0) " $eligible linked and ready." else "",
                Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun VideoRow(
    row: ItemRow, downloadable: Boolean, selected: Boolean, status: DownloadStatus?,
    onClick: () -> Unit, onOpen: () -> Unit, onLink: (() -> Unit)?, onUnlink: (() -> Unit)?,
) {
    var menu by remember { mutableStateOf(false) }
    val item = row.item
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (downloadable) Checkbox(checked = selected, onCheckedChange = { onClick() })
        Thumbnail(
            item.thumbnailUrl, item.durationSec,
            Modifier.padding(start = if (downloadable) 0.dp else 12.dp).width(116.dp).aspectRatio(16f / 9f).alpha(if (item.title.isBlank()) 0.5f else 1f),
            audio = downloadable && row.variantList.all { it.isAudio },
        )
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val note = when {
                status == DownloadStatus.COMPLETED -> "Downloaded"
                status == DownloadStatus.PAUSED -> "Paused"
                status == DownloadStatus.FAILED -> "Download failed"
                status != null -> "In the queue"
                downloadable -> row.variantList.joinToString(", ") { it.label }
                item.author.isNotBlank() -> item.author
                else -> item.blockedReason.orEmpty()
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (status == DownloadStatus.COMPLETED) Icon(
                    Icons.Rounded.CheckCircle, null, Modifier.padding(end = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options for ${item.title}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (item.webUrl != null) DropdownMenuItem(text = { Text("Open original page") }, onClick = { menu = false; onOpen() })
                if (onLink != null) DropdownMenuItem(text = { Text("Link my original file") }, onClick = { menu = false; onLink() })
                if (onUnlink != null) DropdownMenuItem(text = { Text("Remove link") }, onClick = { menu = false; onUnlink() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QualitySheet(rows: List<ItemRow>, settings: AppSettings, onDismiss: () -> Unit, onDownload: (QualityChoice) -> Unit) {
    val files = remember(rows) { rows.map { it.variantList } }
    // Offer only the choices that change something for the selected items.
    val options = remember(files) {
        QualityChoice.entries.filter { q ->
            when (q) {
                QualityChoice.BEST -> true
                QualityChoice.AUDIO -> files.any { VariantPicker.pick(it, q) != null }
                else -> files.any { f -> VariantPicker.pick(f, q) != VariantPicker.pick(f, QualityChoice.BEST) }
            }
        }
    }
    var choice by remember { mutableStateOf(settings.quality.takeIf { it in options } ?: QualityChoice.BEST) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(if (rows.size == 1) "Download 1 file" else "Download ${rows.size} files", style = MaterialTheme.typography.titleLarge)
            options.forEach { q ->
                val picked = files.mapNotNull { VariantPicker.pick(it, q) }
                val known = picked.mapNotNull { it.sizeBytes }
                val size = when {
                    known.isEmpty() -> "Size unknown"
                    known.size < picked.size -> "Over ${Formats.bytes(known.sum())}"
                    else -> Formats.bytes(known.sum())
                }
                Row(
                    Modifier.fillMaxWidth().selectable(selected = choice == q, role = Role.RadioButton) { choice = q }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = choice == q, onClick = null)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(q.label, style = MaterialTheme.typography.titleSmall)
                        Text(
                            picked.groupingBy { it.label }.eachCount().entries.joinToString(", ") { (l, n) -> if (picked.size == 1) l else "$n × $l" },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(size, style = MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            if (settings.wifiOnly) Text(
                "Downloads start on Wi-Fi. You can change this in Settings.", Modifier.padding(bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { onDownload(choice) }, Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.medium) { Text("Start download") }
        }
    }
}
