package com.hzu.campus.data

import kotlinx.serialization.json.*

/** Per-instance preferences; legacy single-card selections migrate without losing content. */
data class InfoCardOptions(
    val contents: List<String> = listOf("course"), val hidden: Boolean = false,
    val background: Boolean = false, val theme: String = "light", val horizontal: Boolean = false
) {
    fun services(): List<String> = if (background) contents.filter { it in listOf("wallet", "utilities") }.distinct() else emptyList()
    fun encode(): String = buildJsonObject {
        put("contents", JsonArray(contents.map { JsonPrimitive(it) })); put("hidden", hidden)
        put("background", background); put("theme", theme); put("horizontal", horizontal)
    }.toString()
    companion object {
        fun decode(raw: String?, legacy: String? = null): InfoCardOptions = runCatching {
            val o = Json.parseToJsonElement(raw ?: return InfoCardOptions(listOf(legacy?.takeIf { it in listOf("course", "utilities", "wallet") } ?: "course"))).jsonObject
            val contents = (o["contents"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                .filter { it in listOf("course", "utilities", "wallet") }.distinct().ifEmpty { listOf("course") }
            InfoCardOptions(contents, o["hidden"]?.jsonPrimitive?.booleanOrNull ?: false,
                o["background"]?.jsonPrimitive?.booleanOrNull ?: false,
                o["theme"]?.jsonPrimitive?.contentOrNull?.takeIf { it in listOf("light", "dark", "blue") } ?: "light",
                o["horizontal"]?.jsonPrimitive?.booleanOrNull ?: false)
        }.getOrElse { InfoCardOptions(listOf(legacy?.takeIf { it in listOf("course", "utilities", "wallet") } ?: "course")) }
        fun stale(at: Long, now: Long): Boolean = at <= 0 || now < at || now - at >= 6 * 60 * 60 * 1000L
    }
}
