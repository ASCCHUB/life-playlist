package com.lifemobilecenter.lifeplaylist.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY pinned DESC, openedAt DESC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    fun observe(id: String): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: String): PlaylistEntity?

    @Query(
        "SELECT i.*, l.variants AS linkedVariants FROM items i " +
            "LEFT JOIN links l ON l.playlistId = i.playlistId AND l.itemKey = i.itemKey " +
            "WHERE i.playlistId = :id ORDER BY i.position"
    )
    fun observeItems(id: String): Flow<List<ItemRow>>

    @Query("SELECT * FROM playlists WHERE source = 'YOUTUBE' AND refreshedAt < :before")
    suspend fun staleYouTube(before: Long): List<PlaylistEntity>

    @Query("SELECT MIN(position) FROM items WHERE playlistId = :id")
    suspend fun firstPosition(id: String): Int?

    @Query("SELECT COUNT(*) FROM items WHERE playlistId = :id")
    suspend fun countItems(id: String): Int

    @Upsert suspend fun upsert(playlist: PlaylistEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertItems(items: List<ItemEntity>)
    @Upsert suspend fun upsertLink(link: LinkEntity)

    @Query("DELETE FROM links WHERE playlistId = :id AND itemKey = :key") suspend fun deleteLink(id: String, key: String)
    @Query("DELETE FROM items WHERE playlistId = :id") suspend fun deleteItems(id: String)
    @Query("DELETE FROM items WHERE playlistId = :id AND itemKey = :key") suspend fun deleteItem(id: String, key: String)
    @Query("DELETE FROM links WHERE playlistId = :id") suspend fun deleteLinks(id: String)
    @Query("DELETE FROM playlists WHERE id = :id") suspend fun deletePlaylist(id: String)
    @Query("UPDATE playlists SET pinned = :pinned WHERE id = :id") suspend fun setPinned(id: String, pinned: Boolean)
    @Query("UPDATE playlists SET folder = :folder WHERE id = :id") suspend fun setFolder(id: String, folder: String?)
    @Query("UPDATE playlists SET openedAt = :time WHERE id = :id") suspend fun setOpened(id: String, time: Long)
    @Query("UPDATE playlists SET itemCount = :count WHERE id = :id") suspend fun setItemCount(id: String, count: Int)

    @Transaction
    suspend fun save(playlist: PlaylistEntity, items: List<ItemEntity>) {
        upsert(playlist)
        deleteItems(playlist.id)
        insertItems(items)
    }

    @Transaction
    suspend fun remove(id: String) {
        deleteLinks(id)
        deleteItems(id)
        deletePlaylist(id)
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads WHERE status != 'COMPLETED' ORDER BY CASE status WHEN 'RUNNING' THEN 0 WHEN 'QUEUED' THEN 1 WHEN 'PAUSED' THEN 2 ELSE 3 END, id")
    fun observeActive(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' AND uri IS NOT NULL ORDER BY completedAt DESC")
    fun observeLibrary(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' AND inHistory = 1 ORDER BY completedAt DESC")
    fun observeHistory(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE playlistId = :playlistId AND (status != 'COMPLETED' OR uri IS NOT NULL)")
    fun observeForPlaylist(playlistId: String): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' AND uri IS NOT NULL")
    suspend fun library(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE id = :id") suspend fun get(id: Long): DownloadEntity?
    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' AND id NOT IN (:busy) ORDER BY id LIMIT 1") suspend fun nextQueued(busy: List<Long>): DownloadEntity?
    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'QUEUED'") suspend fun queuedCount(): Int
    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED', 'RUNNING')") suspend fun unfinishedCount(): Int
    @Query("SELECT id FROM downloads WHERE status != 'COMPLETED'") suspend fun activeIds(): List<Long>

    @Query("SELECT COUNT(*) FROM downloads WHERE playlistId = :playlistId AND itemKey = :itemKey AND url = :url AND (status != 'COMPLETED' OR uri IS NOT NULL)")
    suspend fun countSame(playlistId: String, itemKey: String, url: String): Int

    @Insert suspend fun insert(download: DownloadEntity): Long

    @Query("UPDATE downloads SET status = 'RUNNING', message = NULL, bytesPerSec = 0 WHERE id = :id AND status = 'QUEUED'")
    suspend fun claim(id: Long): Int

    @Query("UPDATE downloads SET status = 'QUEUED', bytesPerSec = 0 WHERE status = 'RUNNING'")
    suspend fun requeueInterrupted()

    @Query("UPDATE downloads SET status = 'QUEUED', bytesPerSec = 0 WHERE id = :id AND status = 'RUNNING'")
    suspend fun requeue(id: Long)

    @Query("UPDATE downloads SET status = 'PAUSED', bytesPerSec = 0, message = NULL WHERE id = :id AND status IN ('QUEUED', 'RUNNING')")
    suspend fun pause(id: Long)

    @Query("UPDATE downloads SET status = 'QUEUED', message = NULL WHERE id = :id AND status IN ('PAUSED', 'FAILED')")
    suspend fun resume(id: Long)

    @Query("UPDATE downloads SET status = 'QUEUED', message = NULL WHERE status IN ('PAUSED', 'FAILED')")
    suspend fun resumeAll()

    @Query("UPDATE downloads SET status = 'FAILED', bytesPerSec = 0, message = :message WHERE id = :id AND status = 'RUNNING'")
    suspend fun fail(id: Long, message: String)

    @Query("UPDATE downloads SET message = :message, bytesPerSec = 0 WHERE id = :id AND status = 'RUNNING'")
    suspend fun note(id: Long, message: String)

    /** Called from the download thread, so it isn't a suspend function. */
    @Query("UPDATE downloads SET downloadedBytes = :bytes, totalBytes = :total, bytesPerSec = :speed, message = NULL WHERE id = :id AND status = 'RUNNING'")
    fun progress(id: Long, bytes: Long, total: Long?, speed: Long)

    @Query("UPDATE downloads SET status = 'COMPLETED', uri = :uri, completedAt = :time, downloadedBytes = :bytes, totalBytes = :bytes, bytesPerSec = 0, message = NULL, inHistory = :inHistory WHERE id = :id AND status = 'RUNNING'")
    suspend fun complete(id: Long, uri: String, time: Long, bytes: Long, inHistory: Boolean): Int

    @Query("UPDATE downloads SET uri = NULL WHERE id = :id") suspend fun forgetFile(id: Long)
    @Query("DELETE FROM downloads WHERE id = :id") suspend fun delete(id: Long)
    @Query("UPDATE downloads SET inHistory = 0 WHERE status = 'COMPLETED'") suspend fun hideHistory()
    @Query("DELETE FROM downloads WHERE status = 'COMPLETED' AND uri IS NULL AND inHistory = 0") suspend fun prune()

    @Transaction
    suspend fun clearHistory() {
        hideHistory()
        prune()
    }
}

@Database(
    entities = [PlaylistEntity::class, ItemEntity::class, LinkEntity::class, DownloadEntity::class],
    version = 1,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun downloads(): DownloadDao
}
