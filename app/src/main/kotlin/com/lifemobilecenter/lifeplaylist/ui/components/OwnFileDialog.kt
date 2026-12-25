package com.lifemobilecenter.lifeplaylist.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.lifemobilecenter.lifeplaylist.core.Formats
import com.lifemobilecenter.lifeplaylist.core.RemoteItem

/** Asks the person to confirm their right to a file before the app offers to download it. */
@Composable
fun OwnFileDialog(file: RemoteItem, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add this file?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(file.title, style = MaterialTheme.typography.titleSmall)
                file.variants.firstOrNull()?.let {
                    Text("${it.label} · ${Formats.bytes(it.sizeBytes)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                PermissionCheck(confirmed) { confirmed = it }
            }
        },
        confirmButton = { Button(onClick = onConfirm, enabled = confirmed) { Text("Add file") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Links the person's own file to one of their YouTube videos. */
@Composable
fun LinkFileDialog(videoTitle: String, busy: Boolean, error: String?, onDismiss: () -> Unit, onLink: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link your original file") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("If \"$videoTitle\" is your video, add a direct link to your own copy, such as an MP4 on your website or cloud storage.")
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Link to your file") }, placeholder = { Text("https://") }, singleLine = true,
                    isError = error != null, supportingText = error?.let { { Text(it) } },
                )
                PermissionCheck(confirmed) { confirmed = it }
            }
        },
        confirmButton = {
            Button(onClick = { onLink(url) }, enabled = confirmed && url.isNotBlank() && !busy) { Text(if (busy) "Checking…" else "Link file") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PermissionCheck(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
        Text("I own this file or have permission to download it.", style = MaterialTheme.typography.bodyMedium)
    }
}
