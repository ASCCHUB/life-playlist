package com.lifemobilecenter.lifeplaylist.core

import com.lifemobilecenter.lifeplaylist.core.UserFacingException.Kind
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

/** Opens Internet Archive items. Files are offered only when the item states an open licence. */
class ArchiveClient(private val http: HttpClient, private val baseUrl: String = "https://archive.org") {

    suspend fun item(id: String): RemotePlaylist {
        val res = http.getText("$baseUrl/metadata/$id")
        if (res.code !in 200..299) throw UserFacingException("The Internet Archive isn't responding (error ${res.code}).", Kind.NETWORK)
        return parse(id, res.body)
    }

    fun parse(id: String, body: String): RemotePlaylist {
        val root = parseObject(body)
        val meta = root.obj("metadata")
            ?: throw UserFacingException("This Internet Archive item doesn't exist or was removed.", Kind.NOT_FOUND)
        if (meta.str("mediatype") == "collection")
            throw UserFacingException("This is a whole collection. Open one item inside it and copy that link.", Kind.BAD_LINK)

        val owner = meta.str("creator").orEmpty()
        val license = meta.str("licenseurl")
        val open = license != null && isOpenLicense(license)
        val restricted = meta.str("access-restricted-item") == "true"
        val blocked = when {
            restricted -> "The Internet Archive only lends this item. It can't be downloaded."
            !open -> "The uploader didn't state an open licence, so downloading is turned off."
            else -> null
        }

        val files = root.arr("files").objects().filter { it.str("private") != "true" && it.str("name") != null }
        val byName = files.associateBy { it.str("name")!! }
        fun isMedia(name: String) = name.substringAfterLast('.', "").lowercase() in MEDIA

        // Derived files point to the file they were made from. Group each family under its first media file.
        fun rootOf(file: JsonObject): String {
            var name = file.str("name")!!
            val visited = HashSet<String>()
            while (visited.add(name)) {
                val parent = byName[name].str("original") ?: break
                if (!isMedia(parent) || parent !in byName) break
                name = parent
            }
            return name
        }

        val groups = files.filter { isMedia(it.str("name")!!) }.groupBy(::rootOf)
        val items = groups.entries
            .sortedWith(compareBy<Map.Entry<String, List<JsonObject>>> {
                byName[it.key].str("track")?.substringBefore('/')?.toIntOrNull() ?: Int.MAX_VALUE
            }.thenComparator { a, b -> naturalCompare(a.key, b.key) })
            .mapNotNull { (rootName, family) ->
                val variants = family.mapNotNull { variant(id, it) }
                    .distinctBy { it.url }
                    .sortedWith(compareBy<MediaVariant> { it.isAudio }.thenByDescending { it.height ?: 0 }.thenByDescending { it.sizeBytes ?: 0 })
                if (variants.isEmpty()) return@mapNotNull null
                RemoteItem(
                    key = rootName,
                    title = family.firstNotNullOfOrNull { it.str("title") }
                        ?: if (groups.size == 1) meta.str("title") ?: prettyName(rootName) else prettyName(rootName),
                    author = owner,
                    durationSec = family.firstNotNullOfOrNull { Formats.parseClockDuration(it.str("length")) },
                    thumbnailUrl = "$baseUrl/services/img/$id",
                    webUrl = "$baseUrl/details/$id",
                    variants = if (blocked == null) variants else emptyList(),
                    blockedReason = blocked,
                )
            }
        if (items.isEmpty()) throw UserFacingException("This item has no video or audio the app can play.", Kind.NOT_FOUND)

        return RemotePlaylist(
            id = "ia:$id", source = SourceType.ARCHIVE,
            title = meta.str("title") ?: id, owner = owner,
            description = meta.str("description").orEmpty().replace(Regex("<[^>]+>"), " ").replace(Regex("""\s+"""), " ").trim(),
            thumbnailUrl = "$baseUrl/services/img/$id", webUrl = "$baseUrl/details/$id",
            license = license?.let(::licenseName), items = items,
        )
    }

    private fun variant(id: String, file: JsonObject): MediaVariant? {
        val name = file.str("name") ?: return null
        val mime = MediaTypes.fromFileName(name) ?: return null
        val audio = MediaTypes.isAudio(mime)
        val height = file.str("height")?.toIntOrNull()?.takeIf { it > 0 }
        val ext = name.substringAfterLast('.').uppercase()
        val path = name.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return MediaVariant(
            label = when {
                audio -> "Audio $ext"
                height != null -> "${height}p $ext"
                else -> ext
            },
            url = "$baseUrl/download/$id/$path", mime = mime,
            sizeBytes = file.str("size")?.toLongOrNull(), isAudio = audio, height = if (audio) null else height,
        )
    }

    private fun prettyName(path: String) =
        path.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { path }

    companion object {
        /** Includes formats the app can't play, because playable files are often made from them. */
        private val MEDIA = setOf(
            "mp4", "m4v", "webm", "mkv", "avi", "mov", "mpg", "mpeg", "ogv", "wmv", "flv",
            "mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "aif", "aiff", "shn",
        )

        fun isOpenLicense(url: String): Boolean {
            val host = runCatching { java.net.URI(url.trim()).host?.lowercase() }.getOrNull() ?: return false
            return host == "creativecommons.org" || host.endsWith(".creativecommons.org")
        }

        fun licenseName(url: String): String {
            val parts = url.trim().substringAfter("creativecommons.org/", "").split('/').filter { it.isNotEmpty() }
            return when {
                parts.size >= 2 && parts[0] == "licenses" ->
                    "CC " + parts[1].uppercase() + (parts.getOrNull(2)?.let { " $it" } ?: "")
                parts.getOrNull(1) == "zero" -> "CC0 (public domain)"
                parts.getOrNull(0) == "publicdomain" -> "Public domain"
                else -> url
            }
        }

        /** Sorts "Part 2" before "Part 10". */
        fun naturalCompare(a: String, b: String): Int {
            val chunk = Regex("""\d+|\D+""")
            val x = chunk.findAll(a.lowercase()).map { it.value }.toList()
            val y = chunk.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val n = x[i].toBigIntegerOrNull(); val m = y[i].toBigIntegerOrNull()
                val c = if (n != null && m != null) n.compareTo(m) else x[i].compareTo(y[i])
                if (c != 0) return c
            }
            return x.size - y.size
        }
    }
}
