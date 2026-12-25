package com.lifemobilecenter.lifeplaylist.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

internal fun parseObject(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

internal fun JsonObject?.obj(name: String): JsonObject? = this?.get(name) as? JsonObject
internal fun JsonObject?.arr(name: String): JsonArray? = this?.get(name) as? JsonArray

/** Text value. Archive.org sends some fields as either one value or a list, so take the first. */
internal fun JsonObject?.str(name: String): String? = this?.get(name).text()

private fun JsonElement?.text(): String? = when (this) {
    is JsonPrimitive -> contentOrNull
    is JsonArray -> firstOrNull().text()
    else -> null
}

internal fun JsonArray?.objects(): List<JsonObject> = this?.filterIsInstance<JsonObject>().orEmpty()
internal fun JsonArray?.firstObj(): JsonObject? = objects().firstOrNull()

/** Saves the files of an item in one database column. */
object VariantCodec {
    fun encode(variants: List<MediaVariant>): String = buildJsonArray {
        variants.forEach { v ->
            add(buildJsonObject {
                put("label", v.label); put("url", v.url); put("mime", v.mime)
                put("size", v.sizeBytes); put("audio", v.isAudio); put("height", v.height)
            })
        }
    }.toString()

    fun decode(text: String): List<MediaVariant> {
        val array = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull()
        return array.objects().mapNotNull { o ->
            MediaVariant(
                label = o.str("label") ?: return@mapNotNull null,
                url = o.str("url") ?: return@mapNotNull null,
                mime = o.str("mime") ?: return@mapNotNull null,
                sizeBytes = o.str("size")?.toLongOrNull(),
                isAudio = o.str("audio") == "true",
                height = o.str("height")?.toIntOrNull(),
            )
        }
    }
}
