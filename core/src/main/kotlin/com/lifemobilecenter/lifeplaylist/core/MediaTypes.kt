package com.lifemobilecenter.lifeplaylist.core

object MediaTypes {
    private val byExtension = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/mp4", "webm" to "video/webm", "mkv" to "video/x-matroska",
        "mp3" to "audio/mpeg", "m4a" to "audio/mp4", "aac" to "audio/aac", "ogg" to "audio/ogg",
        "oga" to "audio/ogg", "opus" to "audio/ogg", "flac" to "audio/flac", "wav" to "audio/x-wav",
    )
    private val aliases = mapOf(
        "audio/mp3" to "audio/mpeg", "audio/x-mp3" to "audio/mpeg", "audio/x-m4a" to "audio/mp4",
        "audio/m4a" to "audio/mp4", "video/x-m4v" to "video/mp4", "audio/wav" to "audio/x-wav",
        "audio/x-flac" to "audio/flac", "audio/opus" to "audio/ogg", "application/ogg" to "audio/ogg",
    )

    /** The MIME type of a supported media file, or null. */
    fun fromFileName(name: String): String? =
        byExtension[name.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()]

    fun normalize(contentType: String?): String? {
        val type = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
        return (aliases[type] ?: type).takeIf { it in byExtension.values }
    }

    fun extension(mime: String): String = byExtension.entries.firstOrNull { it.value == mime }?.key ?: "bin"

    fun isAudio(mime: String) = mime.startsWith("audio/")
}
