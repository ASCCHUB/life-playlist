package com.lifemobilecenter.lifeplaylist.core

import com.lifemobilecenter.lifeplaylist.core.UserFacingException.Kind
import kotlinx.coroutines.CancellationException
import java.io.IOException

sealed interface Resolved {
    data class Playlist(val playlist: RemotePlaylist) : Resolved
    /** A single file. The person must confirm their right to it before it's saved. */
    data class SingleFile(val item: RemoteItem) : Resolved
}

/** Turns any supported link into a playlist or a file. */
class PlaylistResolver(
    private val http: HttpClient,
    private val youTube: YouTubeClient,
    private val archive: ArchiveClient,
    private val feeds: FeedClient,
) {
    suspend fun resolve(input: String): Resolved = friendlyErrors {
        when (val link = LinkParser.parse(input)) {
            is ParsedLink.Invalid -> throw UserFacingException(link.reason, Kind.BAD_LINK)
            is ParsedLink.YouTubePlaylist -> Resolved.Playlist(youTube.playlist(link.playlistId))
            is ParsedLink.ArchiveItem -> Resolved.Playlist(archive.item(link.identifier))
            is ParsedLink.DirectMedia -> Resolved.SingleFile(probeFile(link.url))
            is ParsedLink.FeedOrMedia -> {
                val probe = http.probe(link.url)
                if (MediaTypes.normalize(probe.contentType) != null) Resolved.SingleFile(toItem(link.url, probe))
                else Resolved.Playlist(feeds.feed(link.url))
            }
        }
    }

    suspend fun refresh(playlistId: String, webUrl: String): RemotePlaylist = friendlyErrors {
        when {
            playlistId.startsWith("yt:") -> youTube.playlist(playlistId.removePrefix("yt:"))
            playlistId.startsWith("ia:") -> archive.item(playlistId.removePrefix("ia:"))
            playlistId.startsWith("rss:") -> feeds.feed(webUrl)
            else -> throw UserFacingException("This playlist can't be refreshed.")
        }
    }

    /** Checks a media link the person entered by hand. */
    suspend fun file(input: String): RemoteItem = friendlyErrors {
        when (val link = LinkParser.parse(input)) {
            is ParsedLink.DirectMedia -> probeFile(link.url)
            is ParsedLink.FeedOrMedia -> probeFile(link.url)
            is ParsedLink.Invalid -> throw UserFacingException(link.reason, Kind.BAD_LINK)
            is ParsedLink.YouTubePlaylist -> throw UserFacingException(SourcePolicy.YOUTUBE_REASON, Kind.NOT_AUTHORIZED)
            is ParsedLink.ArchiveItem -> throw UserFacingException("Use Analyze on the Home screen for Internet Archive items.", Kind.BAD_LINK)
        }
    }

    private suspend fun probeFile(url: String) = toItem(url, http.probe(url))

    private fun toItem(url: String, probe: Probe): RemoteItem {
        SourcePolicy.blockedReason(probe.finalUrl)?.let { throw UserFacingException(it, Kind.NOT_AUTHORIZED) }
        val name = probe.fileName ?: runCatching { java.net.URI(url).path }.getOrNull().orEmpty().substringAfterLast('/')
        val html = probe.contentType?.lowercase()?.startsWith("text/") == true
        val mime = MediaTypes.normalize(probe.contentType) ?: MediaTypes.fromFileName(name).takeUnless { html }
            ?: throw UserFacingException("This link isn't a supported video or audio file.", Kind.BAD_LINK)
        val audio = MediaTypes.isAudio(mime)
        return RemoteItem(
            key = url,
            title = name.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { "My file" },
            webUrl = url,
            variants = listOf(
                MediaVariant((if (audio) "Audio " else "") + MediaTypes.extension(mime).uppercase(), url, mime, probe.sizeBytes, audio)
            ),
        )
    }

    private inline fun <T> friendlyErrors(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: UserFacingException) {
        throw e
    } catch (e: IOException) {
        throw UserFacingException(Transfer.friendly(e), Kind.NETWORK, e)
    }
}
