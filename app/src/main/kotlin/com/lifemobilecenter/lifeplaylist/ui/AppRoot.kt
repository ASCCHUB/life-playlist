package com.lifemobilecenter.lifeplaylist.ui

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lifemobilecenter.lifeplaylist.LifePlaylistApp
import com.lifemobilecenter.lifeplaylist.MainActivity
import com.lifemobilecenter.lifeplaylist.R
import com.lifemobilecenter.lifeplaylist.ui.components.AppLogo
import com.lifemobilecenter.lifeplaylist.ui.downloads.DownloadsScreen
import com.lifemobilecenter.lifeplaylist.ui.home.HomeScreen
import com.lifemobilecenter.lifeplaylist.ui.library.LibraryScreen
import com.lifemobilecenter.lifeplaylist.ui.player.PlayerScreen
import com.lifemobilecenter.lifeplaylist.ui.playlists.PlaylistDetailScreen
import com.lifemobilecenter.lifeplaylist.ui.playlists.PlaylistsScreen
import com.lifemobilecenter.lifeplaylist.ui.settings.AboutScreen
import com.lifemobilecenter.lifeplaylist.ui.settings.SettingsScreen
import com.lifemobilecenter.lifeplaylist.ui.theme.BrandBlack
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    PLAYLISTS("playlists", "Playlists", Icons.AutoMirrored.Rounded.PlaylistPlay),
    DOWNLOADS(MainActivity.TAB_DOWNLOADS, "Downloads", Icons.Rounded.Download),
    LIBRARY(MainActivity.TAB_LIBRARY, "Library", Icons.Rounded.VideoLibrary),
}

private fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun AppRoot(sharedLink: MutableStateFlow<String?>, requestedTab: MutableStateFlow<String?>, showIntro: Boolean) {
    var intro by rememberSaveable { mutableStateOf(showIntro) }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        MainContent(sharedLink, requestedTab)
        AnimatedVisibility(visible = intro, enter = fadeIn(tween(0)), exit = fadeOut(tween(350))) {
            Intro(onDone = { intro = false })
        }
    }
}

@Composable
private fun MainContent(sharedLink: MutableStateFlow<String?>, requestedTab: MutableStateFlow<String?>) {
    val nav = rememberNavController()
    val container = (LocalContext.current.applicationContext as LifePlaylistApp).container
    val active by remember { container.database.downloads().observeActive() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val route = nav.currentBackStackEntryAsState().value?.destination?.route
    val shared by sharedLink.collectAsStateWithLifecycle()
    val tab by requestedTab.collectAsStateWithLifecycle()

    LaunchedEffect(shared) {
        if (shared != null) {
            nav.popBackStack(Tab.HOME.route, inclusive = false)
        }
    }
    LaunchedEffect(tab) { tab?.let { nav.openTab(it); requestedTab.value = null } }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (Tab.entries.any { it.route == route }) NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route,
                        onClick = { nav.openTab(t.route) },
                        icon = {
                            BadgedBox(badge = { if (t == Tab.DOWNLOADS && active.isNotEmpty()) Badge { Text("${active.size}") } }) {
                                Icon(t.icon, null)
                            }
                        },
                        label = { Text(t.label, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                            indicatorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        },
    ) { inner ->
        NavHost(
            nav, startDestination = Tab.HOME.route,
            modifier = Modifier.padding(inner).consumeWindowInsets(inner),
            enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
            exitTransition = { fadeOut(tween(160)) },
            popEnterTransition = { fadeIn(tween(220)) },
            popExitTransition = { fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { it / 12 } },
        ) {
            composable(Tab.HOME.route) {
                HomeScreen(
                    sharedLink = shared, onSharedLinkUsed = { sharedLink.value = null },
                    openPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    openPlaylists = { nav.openTab(Tab.PLAYLISTS.route) },
                    openDownloads = { nav.openTab(Tab.DOWNLOADS.route) },
                    openLibrary = { nav.openTab(Tab.LIBRARY.route) },
                    openSettings = { nav.navigate("settings") },
                )
            }
            composable(Tab.PLAYLISTS.route) {
                PlaylistsScreen(
                    openPlaylist = { nav.navigate("playlist/${Uri.encode(it)}") },
                    openHome = { nav.openTab(Tab.HOME.route) },
                )
            }
            composable(Tab.DOWNLOADS.route) {
                DownloadsScreen(
                    openPlayer = { nav.navigate("player/$it") },
                    openPlaylists = { nav.openTab(Tab.PLAYLISTS.route) },
                )
            }
            composable(Tab.LIBRARY.route) {
                LibraryScreen(
                    openPlayer = { nav.navigate("player/$it") },
                    openPlaylists = { nav.openTab(Tab.PLAYLISTS.route) },
                )
            }
            composable("playlist/{id}") { entry ->
                PlaylistDetailScreen(
                    id = entry.arguments?.getString("id").orEmpty(),
                    onBack = { nav.popBackStack() },
                    openDownloads = { nav.openTab(Tab.DOWNLOADS.route) },
                )
            }
            composable("player/{id}") { entry ->
                PlayerScreen(id = entry.arguments?.getString("id")?.toLongOrNull() ?: -1, onBack = { nav.popBackStack() })
            }
            composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, openAbout = { nav.navigate("about") }) }
            composable("about") { AboutScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

/** A short branded opening that continues from the system splash screen. */
@Composable
private fun Intro(onDone: () -> Unit) {
    val scale = remember { Animatable(0.86f) }
    val text = remember { Animatable(0f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow)) }
    LaunchedEffect(Unit) {
        text.animateTo(1f, tween(350, delayMillis = 100))
        delay(450)
        onDone()
    }
    Box(Modifier.fillMaxSize().background(BrandBlack)) {
        Column(
            Modifier.align(Alignment.Center).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            AppLogo(128.dp, Modifier.scale(scale.value))
            Text(
                stringResource(R.string.app_name), Modifier.alpha(text.value),
                style = MaterialTheme.typography.headlineSmall, color = Color.White, textAlign = TextAlign.Center,
            )
        }
        Text(
            stringResource(R.string.brand_name),
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 36.dp).alpha(text.value),
            style = MaterialTheme.typography.titleSmall, color = Color(0xFFB6B4BA),
        )
    }
}
