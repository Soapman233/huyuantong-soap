package com.hzu.campus.data

import kotlinx.serialization.json.*

/** Parsing and composition shared by widgets, reminders and the bridge. */
object CourseData {
    fun parse(raw: String?): List<TimetableCache.Slot> {
        val rows = runCatching { Json.parseToJsonElement(raw ?: "{}").jsonObject["slots"]?.jsonArray }.getOrNull()
            ?: return emptyList()
        return rows.mapNotNull { row -> runCatching {
            val s = row.jsonObject
            fun text(key: String) = s[key]?.jsonPrimitive?.contentOrNull ?: ""
            val start = text("start").toInt(); val end = text("end").toInt()
            val day = text("weekday").toInt()
            require(day in 1..7 && start in 1..12 && end in start..12)
            val name = text("courseName").ifBlank { text("name") }
            require(name.isNotBlank())
            TimetableCache.Slot(name, text("teacher"), text("classroom"), day, start, end,
                s["weeks"]!!.jsonArray.mapNotNull { it.jsonPrimitive.intOrNull }.filter { it in 1..30 }.distinct(), text("note"), text("id").ifBlank { text("courseCode") })
        }.getOrNull() }
    }
    fun official(raw: String?): JsonObject {
        val old = runCatching { Json.parseToJsonElement(raw ?: "{}").jsonObject }.getOrDefault(JsonObject(emptyMap()))
        // Old updateWidgetData wrote unmarked custom rows into tt_cache. Those rows
        // lack courseCode; official rows retained that field in this legacy format.
        val rows = (old["slots"] as? JsonArray ?: JsonArray(emptyList())).filter { row ->
            val o = row as? JsonObject ?: return@filter false
            o["custom"]?.jsonPrimitive?.booleanOrNull != true &&
                (!old.containsKey("customUpdated") || o.containsKey("courseCode"))
        }
        return JsonObject(old + ("slots" to JsonArray(rows)))
    }
    fun compose(officialJson: String?, custom: String?): String {
        val old = official(officialJson)
        val extra = runCatching { Json.parseToJsonElement(custom ?: "[]").jsonArray }.getOrDefault(JsonArray(emptyList()))
        return JsonObject(old + ("slots" to JsonArray(old["slots"]!!.jsonArray + extra))).toString()
    }
}
