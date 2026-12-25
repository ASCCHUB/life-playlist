package com.lifemobilecenter.lifeplaylist

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.room.Room
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.lifemobilecenter.lifeplaylist.core.ArchiveClient
import com.lifemobilecenter.lifeplaylist.core.FeedClient
import com.lifemobilecenter.lifeplaylist.core.HttpClient
import com.lifemobilecenter.lifeplaylist.core.PlaylistResolver
import com.lifemobilecenter.lifeplaylist.core.Transfer
import com.lifemobilecenter.lifeplaylist.core.YouTubeClient
import com.lifemobilecenter.lifeplaylist.data.AppDatabase
import com.lifemobilecenter.lifeplaylist.data.PlaylistRepository
import com.lifemobilecenter.lifeplaylist.data.SettingsRepository
import com.lifemobilecenter.lifeplaylist.download.DownloadEngine
import com.lifemobilecenter.lifeplaylist.download.DownloadWorker
import com.lifemobilecenter.lifeplaylist.download.MediaStorage
import com.lifemobilecenter.lifeplaylist.download.Notifications
import com.lifemobilecenter.lifeplaylist.download.RetentionWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.security.MessageDigest

class LifePlaylistApp : Application(), ImageLoaderFactory {
    val container by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        container.scope.launch {
            container.storage.removeOrphans(container.database.downloads().activeIds())
            // Picks up downloads that were interrupted.
            container.engine.restart()
        }
        RetentionWorker.schedule(this)
    }

    /** Lets thumbnails be made from downloaded video files. */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}

/** Creates the app's shared objects once. */
class AppContainer(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "life_playlist.db").build()
    val settings = SettingsRepository(context)
    val storage = MediaStorage(context)
    val notifications = Notifications(context)

    private val http = HttpClient("LifePlaylistDownloader/${BuildConfig.VERSION_NAME} (Android)")

    val engine = DownloadEngine(
        dao = database.downloads(),
        transfer = Transfer(http),
        storage = storage,
        settings = settings::current,
        schedule = { DownloadWorker.schedule(context, settings.current().wifiOnly) },
        onCompleted = notifications::showDone,
    )

    val playlists = PlaylistRepository(
        dao = database.playlists(),
        downloads = database.downloads(),
        resolver = PlaylistResolver(
            http, YouTubeClient(http, settings::apiKey, appIdentity(context)), ArchiveClient(http), FeedClient(http),
        ),
        engine = engine,
    )

    /** Google checks these when the API key is restricted to this app. */
    private fun appIdentity(context: Context): Map<String, String> = runCatching {
        val pm = context.packageManager
        val signature = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners[0]
        else @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!![0]
        val sha1 = MessageDigest.getInstance("SHA-1").digest(signature.toByteArray()).joinToString("") { "%02X".format(it) }
        mapOf("X-Android-Package" to context.packageName, "X-Android-Cert" to sha1)
    }.getOrDefault(emptyMap())
}
