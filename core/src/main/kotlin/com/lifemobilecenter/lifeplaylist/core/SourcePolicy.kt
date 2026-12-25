package com.lifemobilecenter.lifeplaylist.core

import java.net.URI

/**
 * Decides which addresses the download engine may touch. It is checked when a link is added,
 * again before a transfer starts, and once more on the final address after redirects.
 */
object SourcePolicy {
    const val YOUTUBE_REASON =
        "YouTube doesn't allow apps to download its videos. If this is your own video, link your original file."

    private val youTubeHosts = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")
    private val protectedHosts = youTubeHosts + listOf("googlevideo.com", "ytimg.com", "youtubei.googleapis.com")

    fun isYouTubeHost(host: String) = youTubeHosts.any { host.isOrUnder(it) }

    /** Null when the address may be downloaded. */
    fun blockedReason(url: String): String? {
        val uri = runCatching { URI(url) }.getOrNull()
        val host = uri?.host?.lowercase()?.trimEnd('.') ?: return "This download address isn't valid."
        return when {
            uri.scheme?.lowercase() != "https" -> "Only secure https:// links can be downloaded."
            protectedHosts.any { host.isOrUnder(it) } -> YOUTUBE_REASON
            else -> null
        }
    }

    private fun String.isOrUnder(domain: String) = this == domain || endsWith(".$domain")
}
