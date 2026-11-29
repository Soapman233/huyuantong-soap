package com.hzu.campus.data

import kotlinx.serialization.json.*

/**
 * 课表缓存：把同步到的课表存成 JSON，供小组件离线读取。
 * 存的是 Bridge 输出的 UI JSON（含 weeks 展开数组），解析简单。
 */
object TimetableCache {

    data class Slot(
        val courseName: String,
        val teacher: String,
        val classroom: String,
        val weekday: Int,
        val start: Int,
        val end: Int,
        val weeks: List<Int>,
        val note: String = ""
    )

    fun save(json: String) {
        CredStore.timetableCache = json
        CredStore.timetableCacheAt = System.currentTimeMillis()
    }

    fun load(): Pair<List<Slot>, Long>? {
        val raw = CredStore.timetableCache ?: return null
        return try {
            val o = Json.parseToJsonElement(raw).jsonObject
            val slots = o["slots"]?.jsonArray?.mapNotNull { e ->
                val s = e.jsonObject
                Slot(
                    courseName = s.str("courseName") ?: return@mapNotNull null,
                    teacher = s.str("teacher") ?: "",
                    classroom = s.str("classroom") ?: "",
                    weekday = s.str("weekday")?.toIntOrNull() ?: return@mapNotNull null,
                    start = s.str("start")?.toIntOrNull() ?: 0,
                    end = s.str("end")?.toIntOrNull() ?: 0,
                    weeks = s["weeks"]?.jsonArray?.mapNotNull {
                        (it as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                    } ?: emptyList(),
                    note = s.str("note") ?: ""
                )
            } ?: emptyList()
            slots to CredStore.timetableCacheAt
        } catch (_: Exception) {
            null
        }
    }

    /** 某天（本周）有课的时段列表，按节次排序 */
    fun slotsForDay(weekday: Int, week: Int): List<Slot> {
        val (slots, _) = load() ?: return emptyList()
        return slots.filter { it.weekday == weekday && week in it.weeks }
            .sortedBy { it.start }
    }

    /** 今天是第几周（周一为一周开始），与 Bridge 的算法一致 */
    fun currentWeek(termStart: String?): Int {
        if (termStart.isNullOrBlank()) return 1
        return try {
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
            val start = fmt.parse(termStart) ?: return 1
            val now = java.util.Calendar.getInstance()
            now.set(java.util.Calendar.HOUR_OF_DAY, 0)
            now.set(java.util.Calendar.MINUTE, 0)
            now.set(java.util.Calendar.SECOND, 0)
            val diff = (now.timeInMillis - start.time) / 86400000L
            (diff / 7).toInt() + 1
        } catch (_: Exception) { 1 }
    }
}

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
