package com.hzu.campus.net

import com.hzu.campus.CampusApp
import com.hzu.campus.data.*
import com.hzu.campus.ui.ReminderScheduler
import kotlinx.serialization.json.*

/** One native path for foreground and background timetable fetches. */
object TimetableSync {
    fun refresh(o: JsonObject = JsonObject(emptyMap())): JsonObject = synchronized(Bridge.instance) {
        val client = Bridge.instance
        if (!CredStore.isBound()) throw ZfClient.ZfException(ZfClient.ZfException.Kind.AUTH, "请先绑定教务账号")
        client.setCookie(CredStore.zfCookie ?: "")
        val cal = TermCalendar.calendar()
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val xnm = o["xnm"]?.jsonPrimitive?.contentOrNull ?: (if (month >= 8) year else year - 1).toString()
        val xqm = o["xqm"]?.jsonPrimitive?.contentOrNull ?: if (month >= 8 || month <= 1) "3" else "12"
        try {
            val tt = try { client.fetchTimetable(xnm, xqm) }
            catch (e: ZfClient.ZfException) {
                if (e.kind != ZfClient.ZfException.Kind.AUTH || CredStore.password.isNullOrBlank()) throw e
                client.login(CredStore.username!!, CredStore.password!!)
                CredStore.zfCookie = client.dumpCookie()
                CredStore.zfCookieAt = System.currentTimeMillis()
                client.fetchTimetable(xnm, xqm)
            }
            synchronized(CourseState.lock) {
                // A fetched semester identifies the data, but does not reveal its first Monday.
                if (CredStore.termKey != tt.semesterCode) {
                    CredStore.termKey = tt.semesterCode
                    CredStore.termStart = null
                    CredStore.termConfirmed = false
                }
                if (!CredStore.termConfirmed) {
                    val maxWeek = (tt.slots.flatMap { it.weeks } + tt.practice.flatMap { it.weeks }).maxOrNull() ?: 0
                    if (maxWeek in 1..30) CredStore.termWeeks = maxWeek
                }

                // 把 UI JSON 存给桌面小组件离线用
                val uiJson = buildJsonObject {
                    put("semester", "${tt.student.termName} 第${tt.student.termInYear}学期")
                    put("student", buildJsonObject {
                        put("xh", tt.student.xh)
                        put("name", tt.student.name)
                        put("className", tt.student.className)
                        put("major", tt.student.major)
                    })
                    put("slots", JsonArray(tt.slots.map { s ->
                        buildJsonObject {
                            put("courseName", s.courseName)
                            put("courseCode", s.courseCode)
                            put("teacher", s.teacher)
                            put("classroom", s.classroom)
                            put("building", s.building)
                            put("weekday", s.weekday)
                            put("start", s.startPeriod)
                            put("end", s.endPeriod)
                            put("weeks", JsonArray(s.weeks.sorted().map { JsonPrimitive(it) }))
                            put("rawZcd", s.rawZcd)
                            put("parity", s.parity.name)
                            put("credit", s.credit)
                            put("courseType", s.courseType)
                        }
                    }))
                    put("practice", JsonArray(tt.practice.map { s ->
                        buildJsonObject {
                            put("courseName", s.courseName)
                            put("teacher", s.teacher)
                            put("rawZcd", s.rawZcd)
                            put("credit", s.credit)
                            put("courseType", s.courseType)
                        }
                    }))
                }
                TimetableCache.save(uiJson.toString())
                CredStore.raw.edit().putString("timetable_sync_error", "")
                    .putLong("timetable_sync_attempt_at", System.currentTimeMillis()).apply()
                ReminderScheduler.dataChanged(CampusApp.instance)
                uiJson
            }
        } catch (e: Exception) {
            // Do not persist exception messages: servers may include account/session data.
            val reason = if (e is ZfClient.ZfException && e.kind == ZfClient.ZfException.Kind.AUTH)
                "登录已失效，请重新绑定教务" else "课表同步失败，请检查网络后重试"
            CredStore.raw.edit().putString("timetable_sync_error", reason)
                .putLong("timetable_sync_attempt_at", System.currentTimeMillis()).apply()
            throw e
        }
    }
}
