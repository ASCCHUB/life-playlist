package com.lifemobilecenter.lifeplaylist.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lifemobilecenter.lifeplaylist.core.MediaVariant
import com.lifemobilecenter.lifeplaylist.core.SourceType
import com.lifemobilecenter.lifeplaylist.core.VariantCodec

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val source: SourceType,
    val title: String,
    val owner: String,
    val description: String,
    val thumbnailUrl: String?,
    val webUrl: String,
    val license: String?,
    val itemCount: Int,
    val folder: String?,
    val pinned: Boolean,
    val addedAt: Long,
    val openedAt: Long,
    val refreshedAt: Long,
)

@Entity(tableName = "items", primaryKeys = ["playlistId", "itemKey"])
data class ItemEntity(
    val playlistId: String,
    val itemKey: String,
    val position: Int,
    val title: String,
    val author: String,
    val durationSec: Long?,
    val thumbnailUrl: String?,
    val webUrl: String?,
    val variants: String,
    val blockedReason: String?,
)

/** The person's own file, linked to one of their YouTube videos. Kept apart so a refresh never removes it. */
@Entity(tableName = "links", primaryKeys = ["playlistId", "itemKey"])
data class LinkEntity(val playlistId: String, val itemKey: String, val variants: String)

data class ItemRow(@Embedded val item: ItemEntity, val linkedVariants: String?) {
    val variantList: List<MediaVariant> get() = VariantCodec.decode(linkedVariants ?: item.variants)
}

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, FAILED, COMPLETED }

@Entity(tableName = "downloads", indices = [Index("status"), Index("playlistId")])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: String,
    val itemKey: String,
    val playlistTitle: String,
    val title: String,
    val thumbnailUrl: String?,
    val durationSec: Long?,
    val url: String,
    val fileName: String,
    val mime: String,
    val quality: String,
    val isAudio: Boolean,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val downloadedBytes: Long = 0,
    val totalBytes: Long? = null,
    val bytesPerSec: Long = 0,
    /** The reason for a failure, or why the app is trying again. */
    val message: String? = null,
    /** The saved file. Null until it's finished, and after it's deleted. */
    val uri: String? = null,
    val inHistory: Boolean = true,
    val createdAt: Long,
    val completedAt: Long? = null,
)
