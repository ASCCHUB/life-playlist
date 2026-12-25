package com.lifemobilecenter.lifeplaylist.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection

data class TransferProgress(val bytes: Long, val total: Long?, val bytesPerSec: Long)

/** An error that trying again won't fix. */
class PermanentTransferException(message: String) : IOException(message)

/**
 * Downloads one file into a partial file and resumes it with HTTP range requests.
 * The server's validator (ETag or Last-Modified) is kept beside the partial file,
 * so bytes from two versions of a file are never joined.
 */
class Transfer(
    private val http: HttpClient,
    private val policy: (String) -> String? = SourcePolicy::blockedReason,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val freeSpace: (File) -> Long = { it.usableSpace },
) {
    suspend fun download(
        url: String,
        part: File,
        maxAttempts: Int = 5,
        backoffMs: (Int) -> Long = { attempt -> 2_000L shl (attempt - 1).coerceAtMost(5) },
        onRetry: suspend (attempt: Int, cause: String) -> Unit = { _, _ -> },
        onProgress: (TransferProgress) -> Unit,
    ): Long {
        var attempt = 1
        while (true) {
            try {
                return once(url, part, onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PermanentTransferException) {
                throw e
            } catch (e: IOException) {
                if (attempt >= maxAttempts) throw e
                onRetry(attempt, friendly(e))
                delay(backoffMs(attempt))
                attempt++
            }
        }
    }

    private suspend fun once(url: String, part: File, onProgress: (TransferProgress) -> Unit): Long {
        policy(url)?.let { throw PermanentTransferException(it) }
        part.parentFile?.mkdirs()
        val meta = metaFile(part)
        val validator = meta.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
        if (validator == null && part.exists()) part.delete()
        val have = if (part.exists()) part.length() else 0L

        val headers = buildMap {
            put("Accept-Encoding", "identity")
            if (have > 0 && validator != null) {
                put("Range", "bytes=$have-")
                put("If-Range", validator)
            }
        }
        return http.open(url, headers) { c -> receive(c, part, meta, have, onProgress) }
    }

    private fun receive(
        c: HttpURLConnection, part: File, meta: File, have: Long, onProgress: (TransferProgress) -> Unit,
    ): Long {
        val code = c.responseCode
        policy(c.url.toString())?.let { throw PermanentTransferException(it) }
        if (code == 416) {
            val total = c.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            if (total != null && total == have) return have
            discard(part)
            throw IOException("The file changed on the server")
        }
        if (code == 408 || code == 429 || code >= 500) throw IOException("The server is busy (error $code)")
        if (code !in 200..299) throw PermanentTransferException(
            when (code) {
                401, 403 -> "The website doesn't allow this download (error $code)."
                404, 410 -> "The file is no longer available (error $code)."
                else -> "The website refused the download (error $code)."
            }
        )
        if (c.contentType?.lowercase()?.startsWith("text/html") == true)
            throw PermanentTransferException("This link opens a web page, not a media file.")

        val range = c.getHeaderField("Content-Range")
        val resumed = code == 206 && have > 0 &&
            range?.substringAfter("bytes ", "")?.substringBefore('-')?.trim()?.toLongOrNull() == have
        if (code == 206 && !resumed) {
            discard(part)
            throw IOException("The server sent the wrong part of the file")
        }
        val start = if (resumed) have else 0L
        val length = c.getHeaderField("Content-Length")?.toLongOrNull()
        val total = if (resumed) range?.substringAfterLast('/')?.toLongOrNull() ?: length?.plus(start) else length
        if (total != null && total - start > freeSpace(part.absoluteFile.parentFile!!) - RESERVE)
            throw PermanentTransferException("There isn't enough free storage for this file (${Formats.bytes(total)}).")

        if (!resumed) {
            // Weak ETags can't be used to resume, so fall back to the modified date.
            val tag = c.getHeaderField("ETag")?.takeUnless { it.startsWith("W/") } ?: c.getHeaderField("Last-Modified")
            if (tag != null) meta.writeText(tag) else meta.delete()
        }

        var bytes = start
        var windowStart = clock()
        var windowBytes = 0L
        var speed = 0L
        onProgress(TransferProgress(bytes, total, 0))
        c.inputStream.use { input ->
            FileOutputStream(part, resumed).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    bytes += n
                    windowBytes += n
                    val elapsed = clock() - windowStart
                    if (elapsed >= 500) {
                        val now = windowBytes * 1000 / elapsed
                        speed = if (speed == 0L) now else (speed * 6 + now * 4) / 10
                        onProgress(TransferProgress(bytes, total, speed))
                        windowStart = clock()
                        windowBytes = 0
                    }
                }
            }
        }
        if (total != null && bytes < total) throw IOException("The connection was lost")
        if (bytes == 0L) throw PermanentTransferException("The file is empty.")
        onProgress(TransferProgress(bytes, total ?: bytes, speed))
        return bytes
    }

    companion object {
        private const val RESERVE = 20L * 1024 * 1024

        private fun metaFile(part: File) = File(part.path + ".meta")

        fun discard(part: File) {
            part.delete()
            metaFile(part).delete()
        }

        fun friendly(e: Throwable): String = when (e) {
            is PermanentTransferException, is UserFacingException -> e.message ?: "The download failed."
            is java.net.UnknownHostException, is java.net.ConnectException -> "No internet connection."
            is java.net.SocketTimeoutException -> "The connection timed out."
            is javax.net.ssl.SSLException -> "A secure connection couldn't be made."
            is IOException -> e.message?.takeIf { it.startsWith("The ") } ?: "The connection was lost."
            else -> "Something went wrong."
        }
    }
}
