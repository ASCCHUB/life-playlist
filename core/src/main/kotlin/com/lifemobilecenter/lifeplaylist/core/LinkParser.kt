package com.lifemobilecenter.lifeplaylist.core

import java.net.URI
import java.net.URLDecoder

sealed interface ParsedLink {
    data class YouTubePlaylist(val playlistId: String) : ParsedLink
    data class ArchiveItem(val identifier: String) : ParsedLink
    data class DirectMedia(val url: String) : ParsedLink
    /** Any other https page: it may be a podcast feed or a media file with no extension. */
    data class FeedOrMedia(val url: String) : ParsedLink
    data class Invalid(val reason: String) : ParsedLink
}

object LinkParser {
    private val urlInText = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)
    private val playlistId = Regex("""^[A-Za-z0-9_-]{10,64}$""")
    private val barePlaylistId = Regex("""^(PL|UU|FL|OL)[A-Za-z0-9_-]{10,62}$""")
    private val archiveId = Regex("""^[A-Za-z0-9][A-Za-z0-9._-]{1,100}$""")

    fun parse(input: String): ParsedLink {
        val text = input.trim()
        if (text.isEmpty()) return ParsedLink.Invalid("Paste a playlist link first.")
        if (barePlaylistId.matches(text)) return ParsedLink.YouTubePlaylist(text)

        // Shared text often holds a title followed by the link.
        val found = urlInText.find(text)?.value?.trimEnd('.', ',', ')', ';')
            ?: if (looksLikeHost(text)) "https://$text" else null
            ?: return ParsedLink.Invalid("That doesn't look like a link. Copy the full address and try again.")

        val uri = runCatching { URI(found.replace(" ", "%20").replace("|", "%7C")) }.getOrNull()
        val host = uri?.host?.lowercase()
            ?: return ParsedLink.Invalid("That link can't be read. Copy it again from the source.")
        val path = uri.path.orEmpty()

        if (SourcePolicy.isYouTubeHost(host)) return parseYouTube(uri)

        if (host == "archive.org" || host == "www.archive.org") {
            val parts = path.split('/').filter { it.isNotEmpty() }
            if (parts.size >= 2 && parts[0] in setOf("details", "embed", "download", "metadata")) {
                val isFile = parts[0] == "download" && parts.size > 2
                if (!isFile && archiveId.matches(parts[1])) return ParsedLink.ArchiveItem(parts[1])
            }
        }
        // Encrypted connections only, for the app's pages and its downloads.
        val secure = "https" + found.substring(found.indexOf("://"))
        SourcePolicy.blockedReason(secure)?.let { return ParsedLink.Invalid(it) }
        return if (MediaTypes.fromFileName(path) != null) ParsedLink.DirectMedia(secure)
        else ParsedLink.FeedOrMedia(secure)
    }

    private fun parseYouTube(uri: URI): ParsedLink {
        val id = queryParam(uri, "list")
        return when {
            id == null -> ParsedLink.Invalid(
                "This is a single YouTube video. Open the playlist, tap Share and copy the playlist link."
            )
            id == "WL" || id == "LL" || id == "HL" ->
                ParsedLink.Invalid("Watch Later, Liked videos and History are private, so YouTube doesn't share them with apps.")
            id.startsWith("RD") ->
                ParsedLink.Invalid("This is an automatic YouTube Mix. Mixes aren't real playlists and can't be opened.")
            !playlistId.matches(id) -> ParsedLink.Invalid("The playlist ID in this link isn't valid.")
            else -> ParsedLink.YouTubePlaylist(id)
        }
    }

    private fun queryParam(uri: URI, name: String): String? =
        uri.rawQuery?.split('&')
            ?.firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }

    private fun looksLikeHost(text: String) =
        !text.contains(' ') && Regex("""^[a-z0-9-]+(\.[a-z0-9-]+)+(/.*)?$""", RegexOption.IGNORE_CASE).matches(text)
}
