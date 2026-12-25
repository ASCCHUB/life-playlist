package com.lifemobilecenter.lifeplaylist.core

import java.util.Locale

object Formats {
    private val iso = Regex("""^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)(?:\.\d+)?S)?)?$""")

    /** YouTube durations, such as PT1H2M3S. */
    fun parseIsoDuration(text: String?): Long? {
        val m = iso.matchEntire(text ?: return null) ?: return null
        val (d, h, min, s) = m.destructured
        return (d.toLongOrNull() ?: 0) * 86_400 + (h.toLongOrNull() ?: 0) * 3_600 +
            (min.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)
    }

    /** Feed and archive durations: 596.5, 09:56 or 1:02:03. */
    fun parseClockDuration(text: String?): Long? {
        val parts = text?.trim()?.takeIf { it.isNotEmpty() }?.split(':') ?: return null
        if (parts.size > 3) return null
        var total = 0.0
        for (p in parts) total = total * 60 + (p.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: return null)
        return total.toLong()
    }

    fun duration(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "--:--"
        val h = seconds / 3600; val m = seconds % 3600 / 60; val s = seconds % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    fun bytes(count: Long?): String {
        if (count == null || count < 0) return "Unknown size"
        if (count < 1024) return "$count B"
        var value = count / 1024.0
        var unit = 0
        val units = listOf("KB", "MB", "GB", "TB")
        while (value >= 1024 && unit < units.lastIndex) { value /= 1024; unit++ }
        return String.format(Locale.US, if (value >= 100 || unit == 0) "%.0f %s" else "%.1f %s", value, units[unit])
    }

    fun eta(remaining: Long, bytesPerSec: Long): String? {
        if (bytesPerSec <= 0 || remaining <= 0) return null
        val s = remaining / bytesPerSec
        return when {
            s < 60 -> "${s.coerceAtLeast(1)} sec left"
            s < 3600 -> "${s / 60} min left"
            else -> "${s / 3600} h ${s % 3600 / 60} min left"
        }
    }
}

object FileNames {
    private val illegal = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")

    /** A name that is safe on every Android file system. Urdu, Arabic and emoji titles are kept. */
    fun safe(title: String, fallback: String = "video", maxBytes: Int = 150): String {
        var name = title.replace(illegal, " ").replace(Regex("""\s+"""), " ").trim().trim('.').trim()
        while (name.toByteArray().size > maxBytes) {
            val end = name.length - 1
            // Don't cut an emoji in half.
            name = name.substring(0, if (end > 0 && name[end].isLowSurrogate()) end - 1 else end)
        }
        return name.trim().ifEmpty { fallback }
    }

    fun build(title: String, quality: String, mime: String): String {
        val tag = safe(quality, "").let { if (it.isEmpty()) "" else " ($it)" }
        return safe(title) + tag + "." + MediaTypes.extension(mime)
    }
}
