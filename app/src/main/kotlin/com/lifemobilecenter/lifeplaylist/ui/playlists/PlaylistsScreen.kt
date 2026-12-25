package com.lifemobilecenter.lifeplaylist.ui.playlists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.lifemobilecenter.lifeplaylist.data.PlaylistEntity
import com.lifemobilecenter.lifeplaylist.ui.components.ConfirmDialog
import com.lifemobilecenter.lifeplaylist.ui.components.EmptyState
import com.lifemobilecenter.lifeplaylist.ui.components.Thumbnail
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class PlaylistsViewModel(private val c: AppContainer) : ViewModel() {
    /** Null while loading. */
    val playlists = c.playlists.playlists.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun pin(p: PlaylistEntity) { viewModelScope.launch { c.playlists.setPinned(p.id, !p.pinned) } }
    fun setFolder(p: PlaylistEntity, folder: String?) { viewModelScope.launch { c.playlists.setFolder(p.id, folder) } }
    fun remove(p: PlaylistEntity) { viewModelScope.launch { c.playlists.remove(p.id) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistsScreen(openPlaylist: (String) -> Unit, openHome: () -> Unit) {
    val vm = appViewModel { PlaylistsViewModel(it) }
    val all by vm.playlists.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by remember { mutableStateOf<PlaylistEntity?>(null) }
    var removing by remember { mutableStateOf<PlaylistEntity?>(null) }

    val list = all.orEmpty()
    val folders = list.mapNotNull { it.folder }.distinct().sorted()
    val activeFolder = folder?.takeIf { it in folders }
    val shown = list.filter { p ->
        (activeFolder == null || p.folder == activeFolder) &&
            (query.isBlank() || p.title.contains(query.trim(), true) || p.owner.contains(query.trim(), true))
    }

    moving?.let { p -> FolderDialog(p, folders, { moving = null }) { vm.setFolder(p, it) } }
    removing?.let { p ->
        ConfirmDialog(
            "Remove this playlist?", "\"${p.title}\" will leave your list. Files you already downloaded stay on your phone.",
            "Remove", { removing = null },
        ) { vm.remove(p) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Playlists") }) }) { inner ->
        LazyColumn(Modifier.fillMaxSize().padding(inner), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (list.isNotEmpty()) item {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true, shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        placeholder = { Text("Search playlists") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    )
                    if (folders.isNotEmpty()) Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(selected = activeFolder == null, onClick = { folder = null }, label = { Text("All") })
                        folders.forEach { f -> FilterChip(selected = activeFolder == f, onClick = { folder = f }, label = { Text(f) }) }
                    }
                }
            }
            items(shown, key = { it.id }) { p ->
                PlaylistRow(p, { openPlaylist(p.id) }, { vm.pin(p) }, { moving = p }, { removing = p }, Modifier.animateItem())
            }
            if (all != null && list.isEmpty()) item {
                EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "No playlists yet", "Paste a playlist link on the Home screen to add your first one.") {
                    Button(onClick = openHome) { Text("Add a playlist") }
                }
            } else if (all != null && shown.isEmpty()) item {
                EmptyState(Icons.Rounded.Search, "No matches", "Try another name or folder.")
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    p: PlaylistEntity, onOpen: () -> Unit, onPin: () -> Unit, onMove: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 20.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(p.thumbnailUrl, null, Modifier.width(120.dp).aspectRatio(16f / 9f))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.pinned) Icon(Icons.Rounded.PushPin, "Pinned", Modifier.padding(end = 4.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
                Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Text(
                listOfNotNull(p.source.label, "${p.itemCount} ${if (p.itemCount == 1) "item" else "items"}", p.folder).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        androidx.compose.foundation.layout.Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More options for ${p.title}") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(if (p.pinned) "Unpin" else "Pin to top") }, onClick = { menu = false; onPin() })
                DropdownMenuItem(text = { Text("Move to folder") }, onClick = { menu = false; onMove() })
                DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onRemove() })
            }
        }
    }
}

@Composable
private fun FolderDialog(p: PlaylistEntity, folders: List<String>, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var name by remember { mutableStateOf(p.folder.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, label = { Text("Folder name") }, singleLine = true)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    folders.forEach { f -> FilterChip(selected = name == f, onClick = { name = f }, label = { Text(f) }) }
                }
                Text("Leave it empty to take the playlist out of its folder.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { onDismiss(); onSave(name) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
