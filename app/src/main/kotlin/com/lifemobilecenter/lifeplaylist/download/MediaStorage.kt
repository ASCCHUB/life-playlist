package com.lifemobilecenter.lifeplaylist.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.lifemobilecenter.lifeplaylist.core.FileNames
import com.lifemobilecenter.lifeplaylist.core.MediaTypes
import com.lifemobilecenter.lifeplaylist.core.PermanentTransferException
import com.lifemobilecenter.lifeplaylist.core.Transfer
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.coroutineContext

/** Where files are kept. An interface, so the download queue can be tested without a phone. */
interface FileStore {
    fun part(id: Long): File
    suspend fun publish(part: File, name: String, mime: String, playlist: String, settings: AppSettings): String
    suspend fun delete(uri: String): Boolean
    fun exists(uri: String): Boolean
}

/** Moves finished files to where the person can find them, and deletes them again. */
class MediaStorage(private val context: Context) : FileStore {
    private val resolver get() = context.contentResolver

    /** Unfinished downloads stay in the app's own folder, where other apps don't see them. */
    private val partDir: File
        get() = (context.getExternalFilesDir("parts") ?: File(context.filesDir, "parts")).apply { mkdirs() }

    override fun part(id: Long) = File(partDir, "$id.part")

    /** Removes leftovers that no longer belong to a download. */
    suspend fun removeOrphans(activeIds: Collection<Long>) = withContext(Dispatchers.IO) {
        partDir.listFiles()?.forEach { f ->
            if (f.name.substringBefore('.').toLongOrNull() !in activeIds) f.delete()
        }
        Unit
    }

    fun freeBytes(): Long = partDir.usableSpace

    override suspend fun publish(part: File, name: String, mime: String, playlist: String, settings: AppSettings): String =
        withContext(Dispatchers.IO) {
            val sub = if (settings.organize) FileNames.safe(playlist, "Playlist", 80) else null
            val uri = when {
                settings.folderUri != null -> toChosenFolder(part, name, mime, sub, Uri.parse(settings.folderUri))
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> toMediaStore(part, name, mime, sub)
                else -> toAppFolder(part, name, mime, sub)
            }
            Transfer.discard(part)
            uri.toString()
        }

    private suspend fun toMediaStore(part: File, name: String, mime: String, sub: String?): Uri {
        val audio = MediaTypes.isAudio(mime)
        val collection = if (audio) MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val root = if (audio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, listOfNotNull(root, FOLDER, sub).joinToString("/"))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("The file couldn't be saved")
        return finishOrRemove(uri) {
            copy(part, uri)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
    }

    private suspend fun toChosenFolder(part: File, name: String, mime: String, sub: String?, tree: Uri): Uri {
        val lost = "The save folder isn't available any more. Choose it again in Settings."
        val root = DocumentFile.fromTreeUri(context, tree)?.takeIf { it.canWrite() } ?: throw PermanentTransferException(lost)
        val dir = if (sub == null) root else root.findFile(sub)?.takeIf { it.isDirectory } ?: root.createDirectory(sub) ?: root
        val uri = dir.createFile(mime, name)?.uri ?: throw PermanentTransferException(lost)
        return finishOrRemove(uri) { copy(part, uri) }
    }

    /** Android 8 and 9: the app's own folder, so no storage permission is needed. */
    private fun toAppFolder(part: File, name: String, mime: String, sub: String?): Uri {
        val type = if (MediaTypes.isAudio(mime)) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val base = context.getExternalFilesDir(type) ?: throw IOException("The phone's storage isn't available")
        val dir = (if (sub == null) base else File(base, sub)).apply { mkdirs() }
        var target = File(dir, name)
        var n = 1
        while (target.exists()) target = File(dir, "${name.substringBeforeLast('.')} (${n++}).${name.substringAfterLast('.')}")
        if (!part.renameTo(target)) part.copyTo(target)
        return FileProvider.getUriForFile(context, "${context.packageName}.files", target)
    }

    private suspend fun copy(part: File, uri: Uri) {
        val out = resolver.openOutputStream(uri) ?: throw IOException("The file couldn't be saved")
        out.use { o ->
            part.inputStream().use { input ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                }
            }
        }
    }

    private inline fun finishOrRemove(uri: Uri, block: () -> Unit): Uri = try {
        block()
        uri
    } catch (e: Throwable) {
        remove(uri)
        throw e
    }

    override suspend fun delete(uri: String): Boolean =
        withContext(Dispatchers.IO) { remove(Uri.parse(uri)) || !exists(uri) }

    private fun remove(uri: Uri): Boolean = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(resolver, uri)
        else resolver.delete(uri, null, null) > 0
    }.getOrDefault(false)

    /** False only when the file is really gone, for example deleted in the Gallery. */
    override fun exists(uri: String): Boolean = try {
        resolver.openFileDescriptor(Uri.parse(uri), "r")?.close()
        true
    } catch (e: FileNotFoundException) {
        false
    } catch (e: IllegalArgumentException) {
        false
    } catch (e: Exception) {
        true
    }

    companion object { const val FOLDER = "Life Playlist" }
}
