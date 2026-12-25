package com.lifemobilecenter.lifeplaylist.ui.settings

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lifemobilecenter.lifeplaylist.AppContainer
import com.lifemobilecenter.lifeplaylist.BuildConfig
import com.lifemobilecenter.lifeplaylist.core.QualityChoice
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import com.lifemobilecenter.lifeplaylist.data.SettingsRepository
import com.lifemobilecenter.lifeplaylist.data.ThemeMode
import com.lifemobilecenter.lifeplaylist.ui.components.ConfirmDialog
import com.lifemobilecenter.lifeplaylist.ui.components.appViewModel
import com.lifemobilecenter.lifeplaylist.ui.openLink
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings = c.settings.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun change(block: suspend SettingsRepository.() -> Unit) { viewModelScope.launch { c.settings.block() } }

    fun setWifiOnly(on: Boolean) {
        viewModelScope.launch {
            c.settings.setWifiOnly(on)
            c.engine.restart()
        }
    }

    fun setSaveHistory(on: Boolean) {
        viewModelScope.launch {
            c.settings.setSaveHistory(on)
            if (!on) c.database.downloads().clearHistory()
        }
    }

    fun clearHistory() { viewModelScope.launch { c.database.downloads().clearHistory() } }
}

private enum class Dialog { THEME, QUALITY, PARALLEL, API_KEY, CLEAR_HISTORY, HISTORY_OFF }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, openAbout: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<Dialog?>(null) }
    val close = { dialog = null }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            vm.change { setFolder(uri.toString()) }
        }
    }

    when (dialog) {
        Dialog.THEME -> ChoiceDialog("Theme", ThemeMode.entries, s.theme, { it.label }, close) { vm.change { setTheme(it) } }
        Dialog.QUALITY -> ChoiceDialog("Preferred quality", QualityChoice.entries, s.quality, { it.label }, close) { vm.change { setQuality(it) } }
        Dialog.PARALLEL -> ChoiceDialog("Downloads at the same time", (1..5).toList(), s.parallel, { "$it" }, close) { vm.change { setParallel(it) } }
        Dialog.API_KEY -> ApiKeyDialog(s.hasOwnApiKey, close) { vm.change { setApiKey(it) } }
        Dialog.CLEAR_HISTORY -> ConfirmDialog("Clear download history?", "Your saved files stay in My Downloads.", "Clear history", close, vm::clearHistory)
        Dialog.HISTORY_OFF -> ConfirmDialog("Turn off history?", "The current history will be cleared. Your saved files stay.", "Turn off", close) { vm.setSaveHistory(false) }
        null -> Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Section("Downloads") {
                Toggle("Download on Wi-Fi only", "Pauses on mobile data", s.wifiOnly) { vm.setWifiOnly(it) }
                Entry("Preferred quality", s.quality.label) { dialog = Dialog.QUALITY }
                Entry("Downloads at the same time", "${s.parallel}") { dialog = Dialog.PARALLEL }
                Toggle("Notify me when a download finishes", null, s.notifyDone) { vm.change { setNotifyDone(it) } }
            }
            Section("Storage") {
                Entry("Save location", s.folderUri?.let(::folderName) ?: "Movies and Music folders") { pickFolder.launch(null) }
                if (s.folderUri != null) Entry("Use the default location", "Movies and Music folders") { vm.change { setFolder(null) } }
                Toggle("Make a folder for each playlist", null, s.organize) { vm.change { setOrganize(it) } }
            }
            Section("YouTube") {
                Entry(
                    "YouTube API key",
                    when {
                        s.hasOwnApiKey -> "Your key is saved and encrypted"
                        BuildConfig.YOUTUBE_API_KEY.isNotBlank() -> "Using the app's key"
                        else -> "Needed to open YouTube playlists"
                    },
                ) { dialog = Dialog.API_KEY }
            }
            Section("Appearance") { Entry("Theme", s.theme.label) { dialog = Dialog.THEME } }
            Section("Privacy") {
                Toggle("Keep download history", null, s.saveHistory) { if (it) vm.setSaveHistory(true) else dialog = Dialog.HISTORY_OFF }
                Entry("Clear download history", null) { dialog = Dialog.CLEAR_HISTORY }
                Toggle("Hide the app's content in Recents", "Also blocks screenshots", s.hideInRecents) { vm.change { setHideInRecents(it) } }
            }
            Section("About") {
                Entry("About Life Playlist Downloader", "Version ${BuildConfig.VERSION_NAME}", openAbout)
                Entry("YouTube Terms of Service", null) { context.openLink("https://www.youtube.com/t/terms") }
                Entry("Google Privacy Policy", null) { context.openLink("https://policies.google.com/privacy") }
            }
        }
    }
}

private fun folderName(uri: String): String = runCatching {
    DocumentsContract.getTreeDocumentId(Uri.parse(uri)).substringAfter(':').ifEmpty { "Storage" }
}.getOrDefault("Chosen folder")

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) { Column(Modifier.fillMaxWidth()) { content() } }
    }
}

@Composable
private fun Entry(title: String, value: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Toggle(title: String, text: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ChoiceDialog(title: String, options: List<T>, current: T, label: (T) -> String, onDismiss: () -> Unit, onPick: (T) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { o ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = o == current, role = Role.RadioButton) { onDismiss(); onPick(o) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = o == current, onClick = null)
                        Text(label(o), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ApiKeyDialog(hasKey: Boolean, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var key by remember { mutableStateOf("") }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("YouTube API key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("YouTube playlists open through Google's official service, which needs a free key. It's stored encrypted on this phone.")
                OutlinedTextField(
                    value = key, onValueChange = { key = it.trim() }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (hasKey) "Replace the saved key" else "Paste your key") },
                    visualTransformation = PasswordVisualTransformation(),
                )
                TextButton(onClick = { context.openLink("https://developers.google.com/youtube/v3/getting-started") }) { Text("How to get a key") }
            }
        },
        confirmButton = { Button(onClick = { onDismiss(); onSave(key) }, enabled = key.length >= 20) { Text("Save key") } },
        dismissButton = {
            if (hasKey) TextButton(onClick = { onDismiss(); onSave(null) }) { Text("Remove key") }
            else TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
