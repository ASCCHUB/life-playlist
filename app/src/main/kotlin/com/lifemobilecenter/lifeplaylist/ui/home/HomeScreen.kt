package com.lifemobilecenter.lifeplaylist.ui.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifemobilecenter.lifeplaylist.AppContainer
import com.lifemobilecenter.lifeplaylist.R
import com.lifemobilecenter.lifeplaylist.core.RemoteItem
import com.lifemobilecenter.lifeplaylist.core.UserFacingException
import com.lifemobilecenter.lifeplaylist.data.AnalyzeResult
import com.lifemobilecenter.lifeplaylist.data.PlaylistEntity
import com.lifemobilecenter.lifeplaylist.ui.components.AppLogo
import com.lifemobilecenter.lifeplaylist.ui.components.OwnFileDialog
import com.lifemobilecenter.lifeplaylist.ui.components.Thumbnail
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val link: String = "",
    val busy: Boolean = false,
    val error: String? = null,
    val needsApiKey: Boolean = false,
    /** A single file waiting for the person to confirm they may download it. */
    val file: RemoteItem? = null,
    /** Set once, when a playlist is ready to open. */
    val open: String? = null,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    val state = MutableStateFlow(HomeState())
    val recent = c.playlists.playlists.map { list -> list.sortedByDescending { it.openedAt }.take(10) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val counts = combine(c.database.downloads().observeActive(), c.database.downloads().observeLibrary()) { a, l -> a.size to l.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0 to 0)
    private var job: Job? = null

    fun setLink(text: String) = state.update { it.copy(link = text, error = null, needsApiKey = false) }

    fun analyze() {
        if (state.value.busy) return
        job = viewModelScope.launch {
            state.update { it.copy(busy = true, error = null, needsApiKey = false) }
            try {
                when (val r = c.playlists.analyze(state.value.link)) {
                    is AnalyzeResult.Opened -> state.update { it.copy(open = r.playlistId, link = "") }
                    is AnalyzeResult.NeedsPermission -> state.update { it.copy(file = r.file) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UserFacingException) {
                state.update { it.copy(error = e.message, needsApiKey = e.kind == UserFacingException.Kind.API_KEY) }
            } catch (e: Exception) {
                state.update { it.copy(error = "Something went wrong. Please try again.") }
            } finally {
                state.update { it.copy(busy = false) }
            }
        }
    }

    fun stop() { job?.cancel() }

    fun confirmFile() {
        val file = state.value.file ?: return
        viewModelScope.launch {
            val id = c.playlists.addOwnLink(file)
            state.update { it.copy(file = null, link = "", open = id) }
        }
    }

    fun dismissFile() = state.update { it.copy(file = null) }
    fun opened() = state.update { it.copy(open = null) }
}

@Composable
fun HomeScreen(
    sharedLink: String?, onSharedLinkUsed: () -> Unit,
    openPlaylist: (String) -> Unit, openPlaylists: () -> Unit, openDownloads: () -> Unit,
    openLibrary: () -> Unit, openSettings: () -> Unit,
) {
    val vm = appViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current

    LaunchedEffect(sharedLink) {
        if (sharedLink != null) {
            vm.setLink(sharedLink)
            vm.analyze()
            onSharedLinkUsed()
        }
    }
    LaunchedEffect(state.open) { state.open?.let { vm.opened(); openPlaylist(it) } }

    state.file?.let { OwnFileDialog(it, onDismiss = vm::dismissFile, onConfirm = vm::confirmFile) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                AppLogo(56.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Text(
                        stringResource(R.string.brand_name), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = openSettings) { Icon(Icons.Rounded.Settings, "Settings") }
            }
        }
        item {
            Surface(
                Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.animateContentSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Open a playlist", style = MaterialTheme.typography.titleMedium)
                    val submit = { focus.clearFocus(); vm.analyze() }
                    OutlinedTextField(
                        value = state.link, onValueChange = vm::setLink, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("YouTube playlist link") }, singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Link, null) },
                        trailingIcon = {
                            if (state.link.isNotEmpty()) IconButton(onClick = { vm.setLink("") }) { Icon(Icons.Rounded.Close, "Clear link") }
                        },
                        shape = MaterialTheme.shapes.medium,
                        isError = state.error != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submit() }),
                    )
                    state.error?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                    if (state.needsApiKey) TextButton(onClick = openSettings) { Text("Open Settings") }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { clipboard.getText()?.text?.trim()?.let(vm::setLink) },
                            modifier = Modifier.weight(1f).height(52.dp), shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp))
                            Text("Paste Link", Modifier.padding(start = 8.dp), maxLines = 1)
                        }
                        Button(
                            onClick = { if (state.busy) vm.stop() else submit() },
                            enabled = state.busy || state.link.isNotBlank(),
                            modifier = Modifier.weight(1.35f).height(52.dp), shape = MaterialTheme.shapes.medium,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            else Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
                            Text(if (state.busy) "Stop" else "Analyze Playlist", Modifier.padding(start = 8.dp), maxLines = 1)
                        }
                    }
                    Text(
                        "Also opens Internet Archive items, podcast feeds and direct links to your own files.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (recent.isNotEmpty()) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent Playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = openPlaylists) { Text("See all") }
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(recent, key = { it.id }) { RecentCard(it) { openPlaylist(it.id) } }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeRow(Icons.Rounded.Download, "Download Manager", if (counts.first == 0) "Nothing in progress" else "${counts.first} in the queue", openDownloads)
                HomeRow(Icons.Rounded.VideoLibrary, "My Downloads", if (counts.second == 0) "No saved files yet" else "${counts.second} saved", openLibrary)
                HomeRow(Icons.Rounded.Settings, "Settings", "Quality, Wi-Fi, storage and theme", openSettings)
            }
        }
    }
}

@Composable
private fun RecentCard(p: PlaylistEntity, onClick: () -> Unit) {
    Column(Modifier.width(172.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Thumbnail(p.thumbnailUrl, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
        Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            "${p.source.label} · ${p.itemCount}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}

@Composable
private fun HomeRow(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimary) }
            Column(Modifier.padding(start = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
