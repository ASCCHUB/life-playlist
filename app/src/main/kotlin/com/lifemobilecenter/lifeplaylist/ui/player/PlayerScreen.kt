package com.lifemobilecenter.lifeplaylist.ui.player

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.lifemobilecenter.lifeplaylist.LifePlaylistApp
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import com.lifemobilecenter.lifeplaylist.ui.shareFiles

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(id: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val dao = remember { (context.applicationContext as LifePlaylistApp).container.database.downloads() }
    var file by remember { mutableStateOf<DownloadEntity?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var controls by remember { mutableStateOf(true) }
    var landscape by rememberSaveable { mutableStateOf(false) }
    var position by rememberSaveable { mutableLongStateOf(0L) }

    val player = remember {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    LaunchedEffect(id) {
        val d = dao.get(id)
        val uri = d?.uri
        if (uri == null) {
            error = "This file is no longer on your phone."
        } else {
            file = d
            player.setMediaItem(MediaItem.fromUri(Uri.parse(uri)), position)
            player.prepare()
            player.playWhenReady = true
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    DisposableEffect(player) {
        val window = activity?.window
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = "This file can't be played on your phone." }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
        player.addListener(listener)
        onDispose {
            position = player.currentPosition
            player.removeListener(listener)
            player.release()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    setShowNextButton(false)
                    setShowPreviousButton(false)
                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { controls = it == android.view.View.VISIBLE })
                }
            },
            onRelease = { it.player = null },
        )
        if (controls || error != null) Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).safeDrawingPadding().padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White) }
            Text(
                file?.title.orEmpty(), Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White,
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            file?.let { f ->
                IconButton(onClick = { context.shareFiles(listOf(f)) }) { Icon(Icons.Rounded.Share, "Share", tint = Color.White) }
                if (!f.isAudio) IconButton(onClick = {
                    landscape = !landscape
                    activity?.requestedOrientation =
                        if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }) { Icon(Icons.Rounded.ScreenRotation, "Rotate screen", tint = Color.White) }
            }
        }
        error?.let { Text(it, Modifier.align(Alignment.Center).padding(32.dp), color = Color.White, style = MaterialTheme.typography.titleMedium) }
    }
}
