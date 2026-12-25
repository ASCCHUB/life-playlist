package com.lifemobilecenter.lifeplaylist.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lifemobilecenter.lifeplaylist.BuildConfig
import com.lifemobilecenter.lifeplaylist.R
import com.lifemobilecenter.lifeplaylist.ui.components.AppLogo

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            )
        },
    ) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppLogo(96.dp)
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(
                "Version ${BuildConfig.VERSION_NAME}\nBy ${stringResource(R.string.brand_name)}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Note(
                "What you can download",
                "Internet Archive items with an open licence, podcast episodes offered by their publishers, and files you own or have permission to use. " +
                    "YouTube playlists can be organized and opened here, but their videos play on YouTube.",
            )
            Note(
                "Your privacy",
                "The app has no ads, accounts or tracking. Your playlists, history and settings stay on this phone. " +
                    "The app connects only to the services whose links you open. YouTube information is refreshed or deleted within 30 days.",
            )
            Note(
                "YouTube API Services",
                "This app uses YouTube API Services. By opening YouTube playlists you agree to the YouTube Terms of Service. " +
                    "Google handles that data under the Google Privacy Policy. Both are linked in Settings. " +
                    "This app isn't made or endorsed by YouTube or Google.",
            )
            Note("Font", "Poppins, used under the SIL Open Font License 1.1.")
        }
    }
}

@Composable
private fun Note(title: String, text: String) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
