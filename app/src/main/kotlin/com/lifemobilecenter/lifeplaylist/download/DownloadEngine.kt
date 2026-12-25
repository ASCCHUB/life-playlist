package com.lifemobilecenter.lifeplaylist.download

import com.lifemobilecenter.lifeplaylist.core.Transfer
import com.lifemobilecenter.lifeplaylist.data.AppSettings
import com.lifemobilecenter.lifeplaylist.data.DownloadDao
import com.lifemobilecenter.lifeplaylist.data.DownloadEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Works through the download queue. The database holds the state of every download, so
 * nothing is lost if Android stops the app. [DownloadWorker] runs [runQueue] in the background.
 */
class DownloadEngine(
    private val dao: DownloadDao,
    private val transfer: Transfer,
    private val storage: FileStore,
    private val settings: suspend () -> AppSettings,
    private val schedule: suspend () -> Unit,
    private val onCompleted: suspend (DownloadEntity) -> Unit,
) {
    /** Only one queue runs at a time, even while an old worker is still stopping. */
    private val session = Mutex()

    /** Guards [running], [jobs] and the status changes that depend on them. */
    private val lock = Mutex()
    private var running = false
    private val jobs = HashMap<Long, Job>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Call after adding or resuming a download. */
    suspend fun kick() {
        val start = lock.withLock { !running }
        if (start) schedule() else wake.trySend(Unit)
    }

    /** Starts the background work again, for example after the Wi-Fi setting changes. */
    suspend fun restart() {
        if (dao.unfinishedCount() > 0) schedule()
    }

    suspend fun runQueue() = session.withLock {
        lock.withLock { running = true }
        try {
            dao.requeueInterrupted()
            coroutineScope {
                while (true) {
                    val limit = settings().parallel
                    while (startNext(limit)) Unit
                    val finished = lock.withLock {
                        // Checked under the lock, so a download added right now isn't missed.
                        (jobs.isEmpty() && dao.queuedCount() == 0).also { if (it) running = false }
                    }
                    if (finished) break
                    wake.receive()
                }
            }
        } finally {
            withContext(NonCancellable) { lock.withLock { running = false; jobs.clear() } }
        }
    }

    /** Starts one queued download. Returns false when there is no room or nothing to start. */
    private suspend fun CoroutineScope.startNext(limit: Int): Boolean = lock.withLock {
        if (jobs.size >= limit) return false
        // A paused download may still be stopping, so its ID stays busy until its job ends.
        val next = dao.nextQueued(jobs.keys.toList()) ?: return false
        if (dao.claim(next.id) == 0) return true
        // Undispatched, so the cleanup below runs even if it's cancelled straight away.
        jobs[next.id] = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                process(next)
            } finally {
                withContext(NonCancellable) { lock.withLock { jobs.remove(next.id) } }
                wake.trySend(Unit)
            }
        }
        true
    }

    private suspend fun process(d: DownloadEntity) {
        val part = storage.part(d.id)
        try {
            val bytes = transfer.download(
                d.url, part,
                onRetry = { attempt, cause -> dao.note(d.id, "$cause Trying again ($attempt of 4)…") },
                onProgress = { dao.progress(d.id, it.bytes, it.total, it.bytesPerSec) },
            )
            val s = settings()
            val uri = storage.publish(part, d.fileName, d.mime, d.playlistTitle, s)
            withContext(NonCancellable) {
                val saved = dao.complete(d.id, uri, System.currentTimeMillis(), bytes, s.saveHistory)
                // It was paused or cancelled in the last moment.
                if (saved == 0) storage.delete(uri) else if (s.notifyDone) onCompleted(d)
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) { dao.requeue(d.id) }
            throw e
        } catch (e: Exception) {
            dao.fail(d.id, Transfer.friendly(e))
        }
    }

    suspend fun pause(id: Long) {
        lock.withLock { dao.pause(id); jobs[id] }?.cancel()
    }

    suspend fun pauseAll() {
        lock.withLock {
            dao.activeIds().forEach { dao.pause(it) }
            jobs.values.toList()
        }.forEach { it.cancel() }
    }

    suspend fun resume(id: Long) {
        dao.resume(id)
        kick()
    }

    suspend fun resumeAll() {
        dao.resumeAll()
        kick()
    }

    suspend fun cancel(id: Long) {
        val job = lock.withLock { dao.delete(id); jobs[id] }
        job?.cancel()
        job?.join()
        Transfer.discard(storage.part(id))
    }

    /** Deletes a finished file. Its history entry stays unless history is off. */
    suspend fun deleteFile(d: DownloadEntity): Boolean {
        val uri = d.uri ?: return true
        if (!storage.delete(uri)) return false
        dao.forgetFile(d.id)
        dao.prune()
        return true
    }

    /** Drops library entries whose files were deleted in another app. */
    suspend fun syncLibrary() = withContext(Dispatchers.IO) {
        dao.library().forEach { d -> if (d.uri != null && !storage.exists(d.uri)) dao.forgetFile(d.id) }
        dao.prune()
    }
}
