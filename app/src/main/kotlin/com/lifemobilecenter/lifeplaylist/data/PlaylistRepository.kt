package com.lifemobilecenter.lifeplaylist.data

import com.lifemobilecenter.lifeplaylist.core.FileNames
import com.lifemobilecenter.lifeplaylist.core.PlaylistResolver
import com.lifemobilecenter.lifeplaylist.core.QualityChoice
import com.lifemobilecenter.lifeplaylist.core.RemoteItem
import com.lifemobilecenter.lifeplaylist.core.RemotePlaylist
import com.lifemobilecenter.lifeplaylist.core.Resolved
import com.lifemobilecenter.lifeplaylist.core.SourcePolicy
import com.lifemobilecenter.lifeplaylist.core.SourceType
import com.lifemobilecenter.lifeplaylist.core.UserFacingException
import com.lifemobilecenter.lifeplaylist.core.VariantCodec
import com.lifemobilecenter.lifeplaylist.core.VariantPicker
import com.lifemobilecenter.lifeplaylist.download.DownloadEngine
import kotlinx.coroutines.flow.Flow

sealed interface AnalyzeResult {
    data class Opened(val playlistId: String) : AnalyzeResult
    data class NeedsPermission(val file: RemoteItem) : AnalyzeResult
}

data class EnqueueResult(val added: Int, val skipped: Int)

class PlaylistRepository(
    private val dao: PlaylistDao,
    private val downloads: DownloadDao,
    private val resolver: PlaylistResolver,
    private val engine: DownloadEngine,
) {
    val playlists: Flow<List<PlaylistEntity>> = dao.observeAll()
    fun playlist(id: String) = dao.observe(id)
    fun items(id: String) = dao.observeItems(id)
    fun downloadsFor(id: String) = downloads.observeForPlaylist(id)

    suspend fun analyze(input: String): AnalyzeResult = when (val r = resolver.resolve(input)) {
        is Resolved.Playlist -> AnalyzeResult.Opened(save(r.playlist, opened = true))
        is Resolved.SingleFile -> AnalyzeResult.NeedsPermission(r.item)
    }

    suspend fun refresh(id: String) {
        val saved = dao.get(id) ?: return
        save(resolver.refresh(id, saved.webUrl), opened = false)
    }

    /** Saves a file the person has confirmed they own or may download. */
    suspend fun addOwnLink(file: RemoteItem): String {
        val now = System.currentTimeMillis()
        val saved = dao.get(LINKS_ID)
        dao.upsert(
            saved?.copy(openedAt = now) ?: PlaylistEntity(
                id = LINKS_ID, source = SourceType.DIRECT, title = "My links", owner = "Added by you",
                description = "Files you own or have permission to download.", thumbnailUrl = null, webUrl = "",
                license = null, itemCount = 0, folder = null, pinned = false, addedAt = now, openedAt = now, refreshedAt = now,
            )
        )
        dao.insertItems(listOf(file.toEntity(LINKS_ID, (dao.firstPosition(LINKS_ID) ?: 1) - 1)))
        dao.setItemCount(LINKS_ID, dao.countItems(LINKS_ID))
        return LINKS_ID
    }

    suspend fun removeOwnLink(key: String) {
        dao.deleteItem(LINKS_ID, key)
        dao.setItemCount(LINKS_ID, dao.countItems(LINKS_ID))
    }

    suspend fun checkFile(url: String): RemoteItem = resolver.file(url)

    suspend fun linkOwnFile(playlistId: String, itemKey: String, file: RemoteItem) =
        dao.upsertLink(LinkEntity(playlistId, itemKey, VariantCodec.encode(file.variants)))

    suspend fun unlink(playlistId: String, itemKey: String) = dao.deleteLink(playlistId, itemKey)
    suspend fun markOpened(id: String) = dao.setOpened(id, System.currentTimeMillis())
    suspend fun setPinned(id: String, pinned: Boolean) = dao.setPinned(id, pinned)
    suspend fun setFolder(id: String, folder: String?) = dao.setFolder(id, folder?.trim()?.ifEmpty { null })
    suspend fun remove(id: String) = dao.remove(id)

    suspend fun enqueue(playlist: PlaylistEntity, rows: List<ItemRow>, choice: QualityChoice): EnqueueResult {
        var added = 0
        for (row in rows) {
            val file = VariantPicker.pick(row.variantList, choice) ?: continue
            if (SourcePolicy.blockedReason(file.url) != null) continue
            if (downloads.countSame(playlist.id, row.item.itemKey, file.url) > 0) continue
            downloads.insert(
                DownloadEntity(
                    playlistId = playlist.id, itemKey = row.item.itemKey, playlistTitle = playlist.title,
                    title = row.item.title, thumbnailUrl = row.item.thumbnailUrl, durationSec = row.item.durationSec,
                    url = file.url, fileName = FileNames.build(row.item.title, file.label, file.mime), mime = file.mime,
                    quality = file.label, isAudio = file.isAudio, totalBytes = file.sizeBytes,
                    createdAt = System.currentTimeMillis(),
                )
            )
            added++
        }
        if (added > 0) engine.kick()
        return EnqueueResult(added, rows.size - added)
    }

    /**
     * YouTube's API rules say saved information must be refreshed or deleted within 30 days.
     * Anything that can't be refreshed in time is emptied, but stays in the list so it can be opened again.
     */
    suspend fun applyYouTubeRetention(now: Long = System.currentTimeMillis()) {
        for (old in dao.staleYouTube(now - 25 * DAY)) {
            try {
                refresh(old.id)
            } catch (e: UserFacingException) {
                if (old.refreshedAt < now - 29 * DAY) dao.save(
                    old.copy(title = "YouTube playlist", owner = "Tap to load it again", description = "", thumbnailUrl = null, itemCount = 0),
                    emptyList(),
                )
            }
        }
    }

    private suspend fun save(p: RemotePlaylist, opened: Boolean): String {
        val now = System.currentTimeMillis()
        val old = dao.get(p.id)
        dao.save(
            PlaylistEntity(
                id = p.id, source = p.source, title = p.title, owner = p.owner, description = p.description,
                thumbnailUrl = p.thumbnailUrl, webUrl = p.webUrl, license = p.license, itemCount = p.items.size,
                folder = old?.folder, pinned = old?.pinned ?: false, addedAt = old?.addedAt ?: now,
                openedAt = if (opened || old == null) now else old.openedAt, refreshedAt = now,
            ),
            p.items.mapIndexed { i, item -> item.toEntity(p.id, i) },
        )
        return p.id
    }

    private fun RemoteItem.toEntity(playlistId: String, position: Int) = ItemEntity(
        playlistId = playlistId, itemKey = key, position = position, title = title, author = author,
        durationSec = durationSec, thumbnailUrl = thumbnailUrl, webUrl = webUrl,
        variants = VariantCodec.encode(variants), blockedReason = blockedReason,
    )

    companion object {
        const val LINKS_ID = "direct:links"
        private const val DAY = 86_400_000L
    }
}
