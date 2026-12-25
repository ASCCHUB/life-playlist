package com.lifemobilecenter.lifeplaylist.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class TextResponse(val code: Int, val body: String, val contentType: String?, val finalUrl: String)

/** What a small request learned about a file without downloading it. */
data class Probe(val finalUrl: String, val contentType: String?, val sizeBytes: Long?, val fileName: String?)

class HttpClient(private val userAgent: String = "LifePlaylistDownloader/1.0 (Android)") {

    /** Runs [block], and closes the connection at once if the coroutine is cancelled. */
    internal suspend fun <T> open(
        url: String,
        headers: Map<String, String>,
        block: (HttpURLConnection) -> T,
    ): T = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", userAgent)
        headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
        val job = coroutineContext.job
        // Reads block, so a second coroutine closes the connection when this one is cancelled.
        val watcher = launch { try { awaitCancellation() } finally { conn.disconnect() } }
        try {
            block(conn)
        } catch (e: Exception) {
            // A disconnect caused by cancelling surfaces as an IOException. Report it as a cancel.
            if (job.isCancelled) throw CancellationException("Cancelled").apply { initCause(e) }
            throw e
        } finally {
            watcher.cancel()
        }
    }

    suspend fun getText(url: String, headers: Map<String, String> = emptyMap(), maxBytes: Int = 16 shl 20): TextResponse =
        open(url, headers) { c ->
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { it.readUpTo(maxBytes) } ?: ByteArray(0)
            TextResponse(code, decode(bytes, c.contentType), c.contentType, c.url.toString())
        }

    suspend fun probe(url: String): Probe =
        open(url, mapOf("Range" to "bytes=0-0", "Accept-Encoding" to "identity")) { c ->
            val code = c.responseCode
            if (code !in 200..299) throw UserFacingException(
                if (code == 404) "Nothing was found at this link (404)."
                else "The website refused this link (error $code).",
                UserFacingException.Kind.NOT_FOUND,
            )
            val size = if (code == 206) c.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
            else c.getHeaderField("Content-Length")?.toLongOrNull()
            Probe(c.url.toString(), c.contentType, size, dispositionName(c.getHeaderField("Content-Disposition")))
        }

    private fun InputStream.readUpTo(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16_384)
        while (true) {
            val n = read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
            if (out.size() > max) throw IOException("Response is too large")
        }
    }

    private fun decode(bytes: ByteArray, contentType: String?): String {
        val name = contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim(' ', '"')
        val charset = name?.takeIf { it.isNotEmpty() }?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    private fun dispositionName(header: String?): String? =
        header?.let { Regex("""filename="?([^";]+)"?""", RegexOption.IGNORE_CASE).find(it) }?.groupValues?.get(1)?.trim()
}
