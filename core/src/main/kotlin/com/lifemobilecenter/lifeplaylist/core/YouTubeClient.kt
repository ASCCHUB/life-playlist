package com.lifemobilecenter.lifeplaylist.core

import com.lifemobilecenter.lifeplaylist.core.UserFacingException.Kind
import kotlinx.serialization.json.JsonObject

/** Reads playlist information with the official YouTube Data API v3. It never touches video streams. */
class YouTubeClient(
    private val http: HttpClient,
    private val apiKey: suspend () -> String?,
    /** X-Android-Package and X-Android-Cert, so the key can be restricted to this app. */
    private val identity: Map<String, String> = emptyMap(),
    private val baseUrl: String = "https://www.googleapis.com/youtube/v3",
) {
    suspend fun playlist(id: String): RemotePlaylist {
        val key = apiKey()?.takeIf { it.isNotBlank() } ?: throw UserFacingException(
            "Add your YouTube API key in Settings to open YouTube playlists.", Kind.API_KEY
        )
        val info = call("playlists?part=snippet,contentDetails&id=$id", key).arr("items").firstObj()
            ?: throw UserFacingException("This playlist is private or doesn't exist.", Kind.NOT_FOUND)
        val snippet = info.obj("snippet")

        class Row(val videoId: String, val snippet: JsonObject?)
        val rows = mutableListOf<Row>()
        var page: String? = null
        do {
            val res = call(
                "playlistItems?part=snippet,contentDetails&maxResults=50&playlistId=$id" +
                    (page?.let { "&pageToken=$it" } ?: ""), key
            )
            res.arr("items").objects().forEach { o ->
                o.obj("contentDetails").str("videoId")?.let { rows += Row(it, o.obj("snippet")) }
            }
            page = res.str("nextPageToken")
        } while (page != null && rows.size < MAX_ITEMS)

        val durations = HashMap<String, Long?>()
        rows.map { it.videoId }.distinct().chunked(50).forEach { ids ->
            call("videos?part=contentDetails&maxResults=50&id=${ids.joinToString(",")}", key)
                .arr("items").objects().forEach { v ->
                    v.str("id")?.let { durations[it] = Formats.parseIsoDuration(v.obj("contentDetails").str("duration")) }
                }
        }

        val seen = HashMap<String, Int>()
        val items = rows.map { r ->
            // The same video can be in a playlist twice, so number the repeats.
            val n = seen.merge(r.videoId, 1, Int::plus)!!
            val available = r.videoId in durations
            RemoteItem(
                key = if (n == 1) r.videoId else "${r.videoId}#$n",
                title = r.snippet.str("title") ?: "Untitled video",
                author = r.snippet.str("videoOwnerChannelTitle").orEmpty(),
                durationSec = durations[r.videoId],
                thumbnailUrl = thumbnail(r.snippet),
                webUrl = "https://www.youtube.com/watch?v=${r.videoId}&list=$id",
                blockedReason = if (available) SourcePolicy.YOUTUBE_REASON
                else "This video is private or was removed from YouTube.",
            )
        }
        return RemotePlaylist(
            id = "yt:$id", source = SourceType.YOUTUBE,
            title = snippet.str("title") ?: "YouTube playlist",
            owner = snippet.str("channelTitle").orEmpty(),
            description = snippet.str("description").orEmpty(),
            thumbnailUrl = thumbnail(snippet) ?: items.firstNotNullOfOrNull { it.thumbnailUrl },
            webUrl = "https://www.youtube.com/playlist?list=$id",
            license = null, items = items,
        )
    }

    private suspend fun call(path: String, key: String): JsonObject {
        // The key goes in a header, so it never shows up in an address or a log.
        val res = http.getText("$baseUrl/$path", identity + ("X-Goog-Api-Key" to key))
        val json = parseObject(res.body)
        if (res.code in 200..299 && json != null) return json
        val error = json?.obj("error")
        val reason = error?.arr("errors").firstObj().str("reason")
        throw when {
            reason == "quotaExceeded" || reason == "dailyLimitExceeded" || reason == "rateLimitExceeded" ->
                UserFacingException("Today's YouTube API limit is used up. It resets at midnight Pacific time.", Kind.QUOTA)
            res.code == 400 && error.str("message").orEmpty().contains("API key", true) ->
                UserFacingException("YouTube rejected the API key. Check it in Settings.", Kind.API_KEY)
            reason == "accessNotConfigured" || error.str("message").orEmpty().contains("has not been used in project") ->
                UserFacingException("Turn on YouTube Data API v3 for your key in Google Cloud Console.", Kind.API_KEY)
            res.code == 404 -> UserFacingException("This playlist is private or doesn't exist.", Kind.NOT_FOUND)
            res.code == 403 -> UserFacingException(
                "YouTube refused the request. The playlist may be private, or the API key may be restricted.", Kind.API_KEY
            )
            else -> UserFacingException("YouTube isn't responding right now (error ${res.code}).", Kind.NETWORK)
        }
    }

    private fun thumbnail(snippet: JsonObject?): String? {
        val t = snippet.obj("thumbnails")
        return listOf("medium", "high", "standard", "default").firstNotNullOfOrNull { t.obj(it).str("url") }
    }

    private companion object { const val MAX_ITEMS = 5_000 }
}
