package com.lifemobilecenter.lifeplaylist.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Runs the real network code against a small server on this computer. */
class NetworkTest {
    private lateinit var server: HttpServer
    private lateinit var dir: File
    private val data = Random(7).nextBytes(3_000_000)
    private val ranges = CopyOnWriteArrayList<String?>()
    private val base get() = "http://127.0.0.1:${server.address.port}"
    private val transfer = Transfer(HttpClient(), policy = { null })

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool(); start() }
        dir = File.createTempFile("lpd", "").apply { delete(); mkdirs() }
    }

    @After fun stop() { server.stop(0); dir.deleteRecursively() }

    private fun HttpExchange.reply(code: Int, body: String, type: String = "application/json") {
        responseHeaders.add("Content-Type", type)
        val b = body.toByteArray(); sendResponseHeaders(code, b.size.toLong()); responseBody.use { it.write(b) }
    }

    /** Serves [data]. [cutAt] drops the connection early; [slow] sends in small, delayed pieces. */
    private fun serve(path: String, etag: () -> String? = { "\"v1\"" }, bytes: () -> ByteArray = { data }, cutAt: () -> Int? = { null }, slow: Boolean = false) =
        server.createContext(path) { x ->
            val range = x.requestHeaders.getFirst("Range"); ranges += range
            val all = bytes()
            val tagOk = x.requestHeaders.getFirst("If-Range").let { it == null || it == etag() }
            val from = range?.takeIf { tagOk }?.removePrefix("bytes=")?.substringBefore('-')?.toInt() ?: 0
            etag()?.let { x.responseHeaders.add("ETag", it) }
            x.responseHeaders.add("Content-Type", "video/mp4")
            if (from >= all.size) { x.responseHeaders.add("Content-Range", "bytes */${all.size}"); x.sendResponseHeaders(416, -1); x.close(); return@createContext }
            if (from > 0) x.responseHeaders.add("Content-Range", "bytes $from-${all.size - 1}/${all.size}")
            x.sendResponseHeaders(if (from > 0) 206 else 200, (all.size - from).toLong())
            try {
                val end = cutAt() ?: all.size
                var p = from
                while (p < end) { val n = minOf(50_000, end - p); x.responseBody.write(all, p, n); x.responseBody.flush(); p += n; if (slow) Thread.sleep(20) }
            } catch (_: Exception) {}
            x.close()
        }

    private fun part() = File(dir, "a.part")

    @Test fun wholeFile() = runBlocking {
        serve("/a")
        val seen = mutableListOf<TransferProgress>()
        assertEquals(3_000_000L, transfer.download("$base/a", part()) { seen += it })
        assertArrayEquals(data, part().readBytes())
        assertEquals(TransferProgress(3_000_000, 3_000_000, seen.last().bytesPerSec), seen.last())
    }

    @Test fun droppedConnectionResumesByItself() = runBlocking {
        val n = AtomicInteger(); val retries = AtomicInteger()
        serve("/a", cutAt = { when (n.incrementAndGet()) { 1 -> 1_000_000; 2 -> 2_000_000; else -> null } })
        transfer.download("$base/a", part(), backoffMs = { 1 }, onRetry = { _, _ -> retries.incrementAndGet() }) {}
        assertArrayEquals(data, part().readBytes())
        assertEquals(2, retries.get())
        assertTrue("later requests resume: $ranges", ranges.drop(1).all { it != null })
    }

    @Test fun pauseThenResume() = runBlocking {
        serve("/a", slow = true)
        val started = CompletableDeferred<Unit>()
        val job = launch(kotlinx.coroutines.Dispatchers.IO) { transfer.download("$base/a", part()) { if (it.bytes > 0) started.complete(Unit) } }
        started.await()
        val t = System.currentTimeMillis(); job.cancelAndJoin()
        assertTrue("pause is quick", System.currentTimeMillis() - t < 1_500)
        val kept = part().length()
        assertTrue("partial file kept: $kept", kept in 1 until 3_000_000)
        transfer.download("$base/a", part()) {}
        assertEquals("bytes=$kept-", ranges.last())
        assertArrayEquals(data, part().readBytes())
    }

    @Test fun changedFileStartsOver() = runBlocking {
        val v2 = Random(9).nextBytes(2_500_000); val n = AtomicInteger()
        serve("/a", etag = { if (n.get() <= 1) "\"v1\"" else "\"v2\"" }, bytes = { if (n.get() <= 1) data else v2 }, cutAt = { null })
        n.set(1)
        File(dir, "a.part").writeBytes(data.copyOf(500_000)); File(dir, "a.part.meta").writeText("\"v1\"")
        n.set(2)
        transfer.download("$base/a", part()) {}
        assertArrayEquals(v2, part().readBytes())
    }

    @Test fun noValidatorNeverStitches() = runBlocking {
        serve("/a", etag = { null })
        part().writeBytes(ByteArray(1000))
        transfer.download("$base/a", part()) {}
        assertNull(ranges.single()); assertArrayEquals(data, part().readBytes())
    }

    @Test fun finishedPartIsAccepted() = runBlocking {
        serve("/a"); part().writeBytes(data); File(dir, "a.part.meta").writeText("\"v1\"")
        assertEquals(3_000_000L, transfer.download("$base/a", part()) {})
    }

    @Test fun permanentErrorsAreNotRetried() = runBlocking {
        val hits = AtomicInteger()
        server.createContext("/404") { hits.incrementAndGet(); it.reply(404, "") }
        server.createContext("/html") { hits.incrementAndGet(); it.reply(200, "<html>", "text/html") }
        for (p in listOf("/404", "/html"))
            assertTrue(runCatching { transfer.download("$base$p", part(), backoffMs = { 1 }) {} }.exceptionOrNull() is PermanentTransferException)
        assertEquals(2, hits.get())
    }

    @Test fun busyServerIsRetried() = runBlocking {
        val hits = AtomicInteger()
        server.createContext("/busy") { hits.incrementAndGet(); it.reply(503, "") }
        assertTrue(runCatching { transfer.download("$base/busy", part(), maxAttempts = 3, backoffMs = { 1 }) {} }.isFailure)
        assertEquals(3, hits.get())
    }

    @Test fun fullStorageStopsBeforeWriting() = runBlocking {
        serve("/a")
        val t = Transfer(HttpClient(), policy = { null }, freeSpace = { 1_000 })
        assertTrue(runCatching { t.download("$base/a", part()) {} }.exceptionOrNull()!!.message!!.contains("storage"))
        assertFalse(part().exists())
    }

    @Test fun redirectToBlockedHostIsStopped() = runBlocking {
        serve("/blocked")
        server.createContext("/r") { it.responseHeaders.add("Location", "$base/blocked"); it.sendResponseHeaders(302, -1); it.close() }
        val t = Transfer(HttpClient(), policy = { if (it.endsWith("/blocked")) "no" else null })
        assertTrue(runCatching { t.download("$base/r", part()) {} }.exceptionOrNull() is PermanentTransferException)
        assertFalse(part().exists())
    }

    @Test fun severalAtOnce() = runBlocking {
        serve("/a", slow = true)
        (1..4).map { i -> async { transfer.download("$base/a", File(dir, "$i.part")) {} } }.forEach { it.await() }
        (1..4).forEach { assertArrayEquals(data, File(dir, "$it.part").readBytes()) }
    }

    @Test fun youTubePagingDurationsAndRemovedVideos() = runBlocking {
        val auth = CopyOnWriteArrayList<String?>()
        server.createContext("/yt/playlists") { auth += it.requestHeaders.getFirst("X-Goog-Api-Key"); it.reply(200, """{"items":[{"snippet":{"title":"Mix","channelTitle":"Ch","thumbnails":{"medium":{"url":"https://t/1.jpg"}}}}]}""") }
        server.createContext("/yt/playlistItems") { x ->
            fun row(id: String) = """{"snippet":{"title":"T $id","videoOwnerChannelTitle":"O"},"contentDetails":{"videoId":"$id"}}"""
            if (x.requestURI.query.contains("pageToken=P2")) x.reply(200, """{"items":[${row("a")},${row("gone")}]}""")
            else x.reply(200, """{"nextPageToken":"P2","items":[${row("a")},${row("b")}]}""")
        }
        server.createContext("/yt/videos") { it.reply(200, """{"items":[{"id":"a","contentDetails":{"duration":"PT1M5S"}},{"id":"b","contentDetails":{"duration":"PT2M"}}]}""") }
        val p = YouTubeClient(HttpClient(), { "KEY" }, baseUrl = "$base/yt").playlist("PLx")
        assertEquals(listOf("a", "b", "a#2", "gone"), p.items.map { it.key })
        assertEquals(65L, p.items[0].durationSec)
        assertTrue(p.items[3].blockedReason!!.contains("removed"))
        assertTrue("YouTube items never have files", p.items.all { it.variants.isEmpty() })
        assertEquals("KEY", auth.single())
    }

    @Test fun youTubeErrors() = runBlocking {
        fun kind(e: Throwable?) = (e as UserFacingException).kind
        suspend fun run(ctx: String, key: String? = "K") = runCatching { YouTubeClient(HttpClient(), { key }, baseUrl = "$base/$ctx").playlist("PLx") }.exceptionOrNull()
        server.createContext("/q") { it.reply(403, """{"error":{"code":403,"message":"q","errors":[{"reason":"quotaExceeded"}]}}""") }
        server.createContext("/k") { it.reply(400, """{"error":{"code":400,"message":"API key not valid.","errors":[{"reason":"badRequest"}]}}""") }
        server.createContext("/e") { it.reply(200, """{"items":[]}""") }
        assertEquals(UserFacingException.Kind.QUOTA, kind(run("q")))
        assertEquals(UserFacingException.Kind.API_KEY, kind(run("k")))
        assertEquals(UserFacingException.Kind.NOT_FOUND, kind(run("e")))
        assertEquals(UserFacingException.Kind.API_KEY, kind(run("e", null)))
    }

    @Test fun probeReadsSizeAndName() = runBlocking {
        server.createContext("/p") { x ->
            x.responseHeaders.add("Content-Type", "video/mp4"); x.responseHeaders.add("Content-Range", "bytes 0-0/999")
            x.responseHeaders.add("Content-Disposition", "attachment; filename=\"My Clip.mp4\"")
            x.sendResponseHeaders(206, 1); x.responseBody.use { it.write(1) }
        }
        val p = HttpClient().probe("$base/p")
        assertEquals(999L, p.sizeBytes); assertEquals("My Clip.mp4", p.fileName)
    }
}
