package com.lifemobilecenter.lifeplaylist.core

/** Where a playlist comes from. Only some sources offer files that may be downloaded. */
enum class SourceType(val label: String) {
    YOUTUBE("YouTube"),
    ARCHIVE("Internet Archive"),
    FEED("Podcast feed"),
    DIRECT("My links"),
}

/** One downloadable file offered by an authorized source. */
data class MediaVariant(
    val label: String,
    val url: String,
    val mime: String,
    val sizeBytes: Long? = null,
    val isAudio: Boolean = false,
    val height: Int? = null,
)

data class RemoteItem(
    val key: String,
    val title: String,
    val author: String = "",
    val durationSec: Long? = null,
    val thumbnailUrl: String? = null,
    val webUrl: String? = null,
    val variants: List<MediaVariant> = emptyList(),
    /** Why nothing can be downloaded. Null when [variants] is not empty. */
    val blockedReason: String? = null,
)

data class RemotePlaylist(
    val id: String,
    val source: SourceType,
    val title: String,
    val owner: String,
    val description: String,
    val thumbnailUrl: String?,
    val webUrl: String,
    val license: String?,
    val items: List<RemoteItem>,
)

/** An error whose message is written for the person using the app. */
class UserFacingException(
    message: String,
    val kind: Kind = Kind.OTHER,
    cause: Throwable? = null,
) : Exception(message, cause) {
    enum class Kind { BAD_LINK, API_KEY, QUOTA, NOT_FOUND, NETWORK, NOT_AUTHORIZED, OTHER }
}
