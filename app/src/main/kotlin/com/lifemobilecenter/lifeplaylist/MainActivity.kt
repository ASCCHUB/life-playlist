package com.lifemobilecenter.lifeplaylist

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lifemobilecenter.lifeplaylist.ui.AppRoot
import com.lifemobilecenter.lifeplaylist.ui.theme.LifePlaylistTheme
import com.lifemobilecenter.lifeplaylist.ui.theme.isDark
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** A link shared from another app, waiting for the Home screen to use it. */
    private val sharedLink = MutableStateFlow<String?>(null)
    private val requestedTab = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) readIntent(intent)

        val container = (application as LifePlaylistApp).container
        var ready = false
        splash.setKeepOnScreenCondition { !ready }

        setContent {
            // Null until the saved theme is known, so the wrong theme never flashes.
            val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = null)
            val current = settings ?: return@setContent
            val dark = isDark(current.theme)
            LaunchedEffect(dark) {
                ready = true
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(current.hideInRecents) {
                if (current.hideInRecents) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            LifePlaylistTheme(dark) {
                AppRoot(sharedLink, requestedTab, showIntro = savedInstanceState == null)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) sharedLink.value = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(4_000)
        intent?.getStringExtra(EXTRA_TAB)?.takeIf { it == TAB_DOWNLOADS || it == TAB_LIBRARY }?.let { requestedTab.value = it }
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val TAB_DOWNLOADS = "downloads"
        const val TAB_LIBRARY = "library"
    }
}
