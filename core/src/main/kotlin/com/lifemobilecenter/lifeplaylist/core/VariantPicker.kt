package com.lifemobilecenter.lifeplaylist.core

enum class QualityChoice(val label: String, val maxHeight: Int?) {
    BEST("Best available", null),
    P1080("Up to 1080p", 1080),
    P720("Up to 720p", 720),
    P480("Up to 480p", 480),
    AUDIO("Audio only", null),
}

object VariantPicker {
    /** The file that best fits [choice], or null if the source doesn't offer one. */
    fun pick(variants: List<MediaVariant>, choice: QualityChoice): MediaVariant? {
        val audio = variants.filter { it.isAudio }
        val video = variants.filter { !it.isAudio }
        if (choice == QualityChoice.AUDIO)
            return audio.firstOrNull { it.mime == "audio/mpeg" } ?: audio.firstOrNull { it.mime == "audio/mp4" } ?: audio.firstOrNull()
        // An audio podcast has no video, so its audio file is the right download.
        if (video.isEmpty()) return pick(audio, QualityChoice.AUDIO)

        val max = choice.maxHeight
        val best = compareBy<MediaVariant> { it.height ?: 0 }
            .thenBy { it.mime == "video/mp4" }
            .thenBy { it.sizeBytes ?: 0 }
        if (max == null) return video.maxWithOrNull(best)
        return video.filter { (it.height ?: 0) in 1..max }.maxWithOrNull(best)
            ?: video.minWithOrNull(compareBy { it.height ?: Int.MAX_VALUE })
    }
}
