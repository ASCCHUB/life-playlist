package com.lifemobilecenter.lifeplaylist.core

import com.lifemobilecenter.lifeplaylist.core.UserFacingException.Kind
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.security.MessageDigest
import javax.xml.parsers.DocumentBuilderFactory

/** Reads podcast and video RSS feeds. Publishers put enclosures in a feed so that apps can download them. */
class FeedClient(private val http: HttpClient) {

    suspend fun feed(url: String): RemotePlaylist {
        val res = http.getText(url)
        if (res.code !in 200..299) throw UserFacingException("The website refused this link (error ${res.code}).", Kind.NOT_FOUND)
        return parse(url, res.body)
    }

    fun parse(url: String, xml: String): RemotePlaylist {
        val notFeed = "This link isn't a playlist, a podcast feed or a media file."
        // Entity declarations are never needed in a feed and can be used for attacks.
        if (xml.contains("<!ENTITY", ignoreCase = true)) throw UserFacingException(notFeed, Kind.BAD_LINK)
        val doc = runCatching {
            DocumentBuilderFactory.newInstance().apply { isExpandEntityReferences = false }
                .newDocumentBuilder().apply { setErrorHandler(null) }
                .parse(InputSource(StringReader(xml.trim())))
        }.getOrNull() ?: throw UserFacingException(notFeed, Kind.BAD_LINK)
        val channel = doc.documentElement?.takeIf { it.tagName.equals("rss", true) }?.child("channel")
            ?: throw UserFacingException(notFeed, Kind.BAD_LINK)

        val image = channel.child("itunes:image")?.getAttribute("href")?.ifBlank { null }
            ?: channel.child("image")?.child("url")?.value()
        val owner = channel.child("itunes:author")?.value().orEmpty()

        val items = channel.children("item").mapNotNull { item ->
            val title = item.child("title")?.value()?.ifBlank { null } ?: "Untitled episode"
            val variants = item.children("enclosure").mapNotNull { e ->
                val link = secure(e.getAttribute("url")) ?: return@mapNotNull null
                val mime = MediaTypes.normalize(e.getAttribute("type")) ?: MediaTypes.fromFileName(link) ?: return@mapNotNull null
                val audio = MediaTypes.isAudio(mime)
                MediaVariant(
                    label = (if (audio) "Audio " else "") + MediaTypes.extension(mime).uppercase(),
                    url = link, mime = mime, isAudio = audio,
                    sizeBytes = e.getAttribute("length").trim().toLongOrNull()?.takeIf { it > 1_000 },
                )
            }
            if (variants.isEmpty()) return@mapNotNull null
            RemoteItem(
                key = item.child("guid")?.value()?.ifBlank { null } ?: variants.first().url,
                title = title, author = owner,
                durationSec = Formats.parseClockDuration(item.child("itunes:duration")?.value()),
                thumbnailUrl = secure(item.child("itunes:image")?.getAttribute("href").orEmpty()) ?: image?.let(::secure),
                webUrl = item.child("link")?.value()?.let(::secure),
                variants = variants,
            )
        }.distinctBy { it.key }
        if (items.isEmpty()) throw UserFacingException("This feed has no episodes to download.", Kind.NOT_FOUND)

        return RemotePlaylist(
            id = "rss:" + sha1(url), source = SourceType.FEED,
            title = channel.child("title")?.value()?.ifBlank { null } ?: "Podcast",
            owner = owner,
            description = channel.child("description")?.value().orEmpty().replace(Regex("<[^>]+>"), " ").trim(),
            thumbnailUrl = image?.let(::secure), webUrl = url,
            license = "Offered by the publisher", items = items,
        )
    }

    /** Upgrades http to https, and drops addresses the app must not download. */
    private fun secure(url: String): String? {
        val u = url.trim().replace(" ", "%20")
        val https = if (u.startsWith("http://", true)) "https://" + u.substring(7) else u
        return https.takeIf { SourcePolicy.blockedReason(it) == null }
    }

    private fun Element.children(name: String): List<Element> = buildList {
        var n = firstChild
        while (n != null) {
            if (n is Element && n.tagName.equals(name, true)) add(n)
            n = n.nextSibling
        }
    }

    private fun Element.child(name: String) = children(name).firstOrNull()
    private fun Element.value(): String = textContent.orEmpty().trim()

    private fun sha1(text: String) =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
