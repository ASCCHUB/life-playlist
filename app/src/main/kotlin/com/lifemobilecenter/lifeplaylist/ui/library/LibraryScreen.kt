package com.lifemobilecenter.lifeplaylist.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifemobilecenter.lifeplaylist.AppContainer
import com.lifemobilecenter.lifeplaylist.core.Formats
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import com.lifemobilecenter.lifeplaylist.ui.components.ConfirmDialog
import com.lifemobilecenter.lifeplaylist.ui.components.EmptyState
import com.lifemobilecenter.lifeplaylist.ui.components.Thumbnail
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import com.lifemobilecenter.lifeplaylist.ui.shareFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class LibrarySort(val label: String) { NEWEST("Newest first"), OLDEST("Oldest first"), NAME("Name"), SIZE("Largest first") }
enum class LibraryFilter(val label: String) { ALL("All"), VIDEO("Video"), AUDIO("Audio") }

class LibraryViewModel(private val c: AppContainer) : ViewModel() {
    val files = c.database.downloads().observeLibrary().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val freeBytes = MutableStateFlow(0L)
    val message = MutableStateFlow<String?>(null)

    fun sync() {
        viewModelScope.launch {
            c.engine.syncLibrary()
            freeBytes.value = withContext(Dispatchers.IO) { c.storage.freeBytes() }
        }
    }

    fun delete(files: List<DownloadEntity>) {
        viewModelScope.launch {
            val failed = files.count { !c.engine.deleteFile(it) }
            message.value = when {
                failed > 0 -> "$failed couldn't be deleted"
                files.size == 1 -> "Deleted"
                else -> "${files.size} files deleted"
            }
            sync()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(openPlayer: (Long) -> Unit, openPlaylists: () -> Unit) {
    val vm = appViewModel { LibraryViewModel(it) }
    val all by vm.files.collectAsStateWithLifecycle()
    val free by vm.freeBytes.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.NEWEST) }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var sortMenu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var deleting by remember { mutableStateOf<List<DownloadEntity>?>(null) }

    LaunchedEffect(Unit) { vm.sync() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }

    val list = all.orEmpty()
    val shown = remember(list, query, sort, filter) {
        list.filter {
            (filter == LibraryFilter.ALL || it.isAudio == (filter == LibraryFilter.AUDIO)) &&
                (query.isBlank() || it.title.contains(query.trim(), true) || it.playlistTitle.contains(query.trim(), true))
        }.let { l ->
            when (sort) {
                LibrarySort.NEWEST -> l.sortedByDescending { it.completedAt }
                LibrarySort.OLDEST -> l.sortedBy { it.completedAt }
                LibrarySort.NAME -> l.sortedBy { it.title.lowercase() }
                LibrarySort.SIZE -> l.sortedByDescending { it.totalBytes ?: 0 }
            }
        }
    }
    val picked = list.filter { it.id in selected }
    BackHandler(enabled = picked.isNotEmpty()) { selected = emptySet() }

    deleting?.let { files ->
        ConfirmDialog(
            if (files.size == 1) "Delete this file?" else "Delete ${files.size} files?",
            "${Formats.bytes(files.sumOf { it.totalBytes ?: 0 })} will be removed from your phone. This can't be undone.",
            "Delete", { deleting = null },
        ) { vm.delete(files); selected = emptySet() }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (picked.isEmpty()) TopAppBar(
                title = { Text("My Downloads") },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, "Sort") }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            LibrarySort.entries.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text(s.label) }, onClick = { sort = s; sortMenu = false },
                                    trailingIcon = { if (s == sort) Icon(Icons.Rounded.CheckCircle, "Selected", Modifier.size(18.dp)) },
                                )
                            }
                        }
                    }
                },
            ) else TopAppBar(
                title = { Text("${picked.size} selected") },
                navigationIcon = { IconButton(onClick = { selected = emptySet() }) { Icon(Icons.Rounded.Close, "Clear selection") } },
                actions = {
                    IconButton(onClick = { context.shareFiles(picked) }) { Icon(Icons.Rounded.Share, "Share") }
                    IconButton(onClick = { deleting = picked }) { Icon(Icons.Rounded.Delete, "Delete") }
                },
            )
        },
    ) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isNotEmpty()) item {
                Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    StorageCard(list, free) { sort = LibrarySort.SIZE }
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        shape = MaterialTheme.shapes.medium, placeholder = { Text("Search downloads") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LibraryFilter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
                    }
                }
            }
            items(shown, key = { it.id }) { d ->
                FileRow(
                    d, isSelected = d.id in selected,
                    onClick = { if (picked.isEmpty()) openPlayer(d.id) else selected = if (d.id in selected) selected - d.id else selected + d.id },
                    onLongClick = { selected = selected + d.id },
                    onShare = { context.shareFiles(listOf(d)) }, onDelete = { deleting = listOf(d) }, modifier = Modifier.animateItem(),
                )
            }
            if (all != null && list.isEmpty()) item {
                EmptyState(Icons.Rounded.VideoLibrary, "No downloads yet", "Finished files appear here, ready to play offline.") {
                    Button(onClick = openPlaylists) { Text("Open playlists") }
                }
            } else if (all != null && shown.isEmpty()) item { EmptyState(Icons.Rounded.Search, "No matches", "Try another name or filter.") }
        }
    }
}

@Composable
private fun StorageCard(files: List<DownloadEntity>, free: Long, onLargest: () -> Unit) {
    val used = files.sumOf { it.totalBytes ?: 0 }
    Surface(onClick = onLargest, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${Formats.bytes(used)} used by ${files.size} ${if (files.size == 1) "file" else "files"}", style = MaterialTheme.typography.titleSmall)
                if (free > 0) Text("${Formats.bytes(free)} free", style = MaterialTheme.typography.bodySmall)
            }
            if (free > 0) LinearProgressIndicator(progress = { (used.toDouble() / (used + free)).toFloat() }, modifier = Modifier.fillMaxWidth())
            Text("Tap to see the largest files first", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    d: DownloadEntity, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit,
    onShare: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Surface(modifier, color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClickLabel = "Select", onLongClick = onLongClick)
                .padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(d.thumbnailUrl ?: d.uri?.takeIf { !d.isAudio }, d.durationSec, Modifier.width(120.dp).aspectRatio(16f / 9f), audio = d.isAudio)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(d.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${Formats.bytes(d.totalBytes)} · ${d.quality}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options for ${d.title}") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; onShare() }, leadingIcon = { Icon(Icons.Rounded.Share, null) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; onDelete() }, leadingIcon = { Icon(Icons.Rounded.Delete, null) })
                }
            }
        }
    }
}
