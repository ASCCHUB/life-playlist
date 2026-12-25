package com.lifemobilecenter.lifeplaylist

import com.lifemobilecenter.lifeplaylist.core.HttpClient
import com.lifemobilecenter.lifeplaylist.core.Transfer
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import com.lifemobilecenter.lifeplaylist.data.DownloadDao
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import com.lifemobilecenter.lifeplaylist.data.DownloadStatus
import com.lifemobilecenter.lifeplaylist.data.DownloadStatus.*
import com.lifemobilecenter.lifeplaylist.download.DownloadEngine
import com.lifemobilecenter.lifeplaylist.download.FileStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/** Tests the real queue and transfer code against a local server. Only the database and storage are stand-ins. */
class DownloadEngineTest {
    private val data = Random(3).nextBytes(1_500_000)
    private lateinit var server: ServerSocket
    private lateinit var dir: File
    private val dao = MemoryDao()
    private val store = FolderStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var worker: Job? = null
    private val schedules = AtomicInteger()
    private var settings = AppSettings(parallel = 2)

    /** Behaves like WorkManager with the REPLACE policy: cancel the old worker, start a new one at once. */
    private val engine: DownloadEngine by lazy {
        DownloadEngine(dao, Transfer(HttpClient(), policy = { null }), store, { settings }, schedule = {
            schedules.incrementAndGet()
            synchronized(this) { worker?.cancel(); worker = scope.launch { engine.runQueue() } }
        }, onCompleted = {})
    }

    @Before fun start() {
        dir = File.createTempFile("engine", "").apply { delete(); mkdirs() }
        server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
    }

    /** A tiny web server. (Android unit tests can't use the one built into Java.) */
    private fun serve(socket: Socket) {
        val reader = socket.getInputStream().bufferedReader()
        val request = generateSequence { reader.readLine()?.ifEmpty { null } }.toList()
        val out = socket.getOutputStream()
        if ("/bad" in request.first()) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val from = request.firstOrNull { it.startsWith("Range:", true) }
            ?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
        val head = if (from > 0) "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes $from-${data.size - 1}/${data.size}"
        else "HTTP/1.1 200 OK"
        out.write("$head\r\nETag: \"1\"\r\nContent-Length: ${data.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
        var p = from
        while (p < data.size) {
            val n = minOf(50_000, data.size - p)
            out.write(data, p, n); out.flush(); p += n
            Thread.sleep(8)
        }
    }

    @After fun stop() { scope.cancel(); server.close(); dir.deleteRecursively() }

    private suspend fun add(path: String = "/ok") = dao.insert(
        DownloadEntity(playlistId = "p", itemKey = "k", playlistTitle = "P", title = "T", thumbnailUrl = null, durationSec = null,
            url = "http://127.0.0.1:${server.localPort}$path", fileName = "f.mp4", mime = "video/mp4", quality = "", isAudio = false, createdAt = 0)
    )

    private suspend fun waitFor(what: String, check: suspend () -> Boolean) =
        try { withTimeout(15_000) { while (!check()) delay(5) } } catch (e: Exception) { fail("$what: ${dao.rows.values.map { it.status }}") }

    private fun assertSaved(id: Long) {
        assertEquals(COMPLETED, dao.rows[id]!!.status)
        assertArrayEquals(data, File(dao.rows[id]!!.uri!!).readBytes())
    }

    @Test fun batchRespectsTheLimitAndOneFailureDoesNotStopIt() = runBlocking {
        val ids = List(3) { add() } + add("/bad") + List(2) { add() }
        engine.kick()
        waitFor("done") { dao.rows.values.none { it.status == QUEUED || it.status == RUNNING } }
        worker!!.join()
        ids.forEach { if (it == ids[3]) assertEquals(FAILED, dao.rows[it]!!.status) else assertSaved(it) }
        assertTrue("at most 2 at once, was ${dao.peak}", dao.peak in 1..2)
        assertNotNull(dao.rows[ids[3]]!!.message)
    }

    @Test fun pauseKeepsBytesAndResumeFinishes() = runBlocking {
        val id = add(); engine.kick()
        waitFor("started") { store.part(id).length() > 100_000 }
        engine.pause(id); worker!!.join()
        assertEquals(PAUSED, dao.rows[id]!!.status)
        assertTrue(store.part(id).length() > 0)
        engine.resume(id)
        waitFor("done") { dao.rows[id]!!.status == COMPLETED }
        assertSaved(id)
    }

    @Test fun tappingPauseAndResumeFastNeverCorruptsTheFile() = runBlocking {
        val id = add(); engine.kick()
        waitFor("started") { store.part(id).length() > 0 }
        repeat(15) { engine.pause(id); engine.resume(id); delay(Random.nextLong(12)) }
        waitFor("done") { dao.rows[id]!!.status == COMPLETED }
        assertSaved(id)
        assertEquals("never two transfers of one file", 1, store.published.get())
    }

    @Test fun cancelRemovesEverything() = runBlocking {
        val id = add(); val other = add(); engine.kick()
        waitFor("started") { store.part(id).length() > 0 }
        engine.cancel(id)
        assertNull(dao.rows[id]); assertFalse(store.part(id).exists())
        waitFor("other") { dao.rows[other]!!.status == COMPLETED }
        assertSaved(other)
    }

    @Test fun androidStoppingTheWorkerLosesNothing() = runBlocking {
        val ids = List(3) { add() }; engine.kick()
        waitFor("started") { store.part(ids[0]).length() > 0 }
        worker!!.cancelAndJoin()
        assertTrue(ids.all { dao.rows[it]!!.status == QUEUED })
        engine.restart()
        waitFor("done") { ids.all { dao.rows[it]!!.status == COMPLETED } }
        ids.forEach(::assertSaved)
    }

    @Test fun replacingTheWorkerMidDownloadIsSafe() = runBlocking {
        val ids = List(4) { add() }; engine.kick()
        repeat(6) { delay(20); engine.restart() }
        waitFor("done") { ids.all { dao.rows[it]!!.status == COMPLETED } }
        ids.forEach(::assertSaved)
        assertEquals(4, store.published.get())
    }

    @Test fun downloadsAddedAsTheQueueEndsAreNotMissed() = runBlocking {
        settings = AppSettings(parallel = 5)
        val ids = List(12) { delay(Random.nextLong(250)); add().also { engine.kick() } }
        waitFor("done") { ids.all { dao.rows[it]!!.status == COMPLETED } }
        ids.forEach(::assertSaved)
    }

    @Test fun pauseAllThenResumeAll() = runBlocking {
        val ids = List(4) { add() }; engine.kick()
        waitFor("started") { store.part(ids[0]).length() > 0 }
        engine.pauseAll(); worker!!.join()
        assertTrue(ids.all { dao.rows[it]!!.status == PAUSED })
        engine.resumeAll()
        waitFor("done") { ids.all { dao.rows[it]!!.status == COMPLETED } }
    }

    private inner class FolderStore : FileStore {
        val published = AtomicInteger()
        override fun part(id: Long) = File(dir, "$id.part")
        override suspend fun publish(part: File, name: String, mime: String, playlist: String, settings: AppSettings): String {
            val out = File(dir, "out${published.incrementAndGet()}-${part.name}")
            part.copyTo(out); Transfer.discard(part)
            return out.path
        }
        override suspend fun delete(uri: String) = File(uri).delete()
        override fun exists(uri: String) = File(uri).exists()
    }

    private class MemoryDao : DownloadDao {
        val rows = ConcurrentHashMap<Long, DownloadEntity>()
        private var next = 1L
        @Volatile var peak = 0
        @Synchronized private fun set(id: Long, from: Set<DownloadStatus>, f: (DownloadEntity) -> DownloadEntity): Int {
            val r = rows[id]?.takeIf { it.status in from } ?: return 0
            rows[id] = f(r); return 1
        }
        private fun sorted() = rows.values.sortedBy { it.id }
        override fun observeActive(): Flow<List<DownloadEntity>> = emptyFlow()
        override fun observeLibrary(): Flow<List<DownloadEntity>> = emptyFlow()
        override fun observeHistory(): Flow<List<DownloadEntity>> = emptyFlow()
        override fun observeForPlaylist(playlistId: String): Flow<List<DownloadEntity>> = emptyFlow()
        override suspend fun library() = sorted().filter { it.status == COMPLETED && it.uri != null }
        override suspend fun get(id: Long) = rows[id]
        override suspend fun nextQueued(busy: List<Long>) = sorted().firstOrNull { it.status == QUEUED && it.id !in busy }
        override suspend fun queuedCount() = rows.values.count { it.status == QUEUED }
        override suspend fun unfinishedCount() = rows.values.count { it.status == QUEUED || it.status == RUNNING }
        override suspend fun activeIds() = sorted().filter { it.status != COMPLETED }.map { it.id }
        override suspend fun countSame(playlistId: String, itemKey: String, url: String) = 0
        @Synchronized private fun put(d: DownloadEntity) = next++.also { rows[it] = d.copy(id = it) }
        override suspend fun insert(download: DownloadEntity) = put(download)
        override suspend fun claim(id: Long) = set(id, setOf(QUEUED)) { it.copy(status = RUNNING, message = null) }
            .also { peak = maxOf(peak, rows.values.count { it.status == RUNNING }) }
        override suspend fun requeueInterrupted() { rows.keys.forEach { requeue(it) } }
        override suspend fun requeue(id: Long) { set(id, setOf(RUNNING)) { it.copy(status = QUEUED) } }
        override suspend fun pause(id: Long) { set(id, setOf(QUEUED, RUNNING)) { it.copy(status = PAUSED) } }
        override suspend fun resume(id: Long) { set(id, setOf(PAUSED, FAILED)) { it.copy(status = QUEUED) } }
        override suspend fun resumeAll() { rows.keys.forEach { resume(it) } }
        override suspend fun fail(id: Long, message: String) { set(id, setOf(RUNNING)) { it.copy(status = FAILED, message = message) } }
        override suspend fun note(id: Long, message: String) { set(id, setOf(RUNNING)) { it.copy(message = message) } }
        override fun progress(id: Long, bytes: Long, total: Long?, speed: Long) { set(id, setOf(RUNNING)) { it.copy(downloadedBytes = bytes, totalBytes = total) } }
        override suspend fun complete(id: Long, uri: String, time: Long, bytes: Long, inHistory: Boolean) =
            set(id, setOf(RUNNING)) { it.copy(status = COMPLETED, uri = uri, completedAt = time, inHistory = inHistory) }
        override suspend fun forgetFile(id: Long) { rows[id]?.let { rows[id] = it.copy(uri = null) } }
        override suspend fun delete(id: Long) { rows.remove(id) }
        override suspend fun hideHistory() {}
        override suspend fun prune() {}
    }
}
