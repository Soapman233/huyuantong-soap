package com.hzu.campus.net

import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.hzu.campus.data.CredStore
import com.hzu.campus.data.TimetableCache
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.util.*

/**
 * H5 <-> 原生 的窄桥。
 * 约定：JS 调 Android.api(path, bodyJson, callbackId)，
 *       原生回 window.__api(callbackId, jsonString)。
 * 只暴露必要方法，不把整个 App 能力开放给页面。
 */
class Bridge(private val ctx: Context, private val web: WebView) {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val io = Dispatchers.IO

    private val zf get() = instance

    companion object {

        /**
         * 后台按间隔自动同步（ClassAlarmWorker 每 15 分钟唤醒时调用）。
     *   检查用户设置的 syncIntervalMin，到期才真正同步；未到期静默返回。
     */
        fun autoSyncNow(): Boolean {
            return try {
                if (!CredStore.isBound()) return false
                val intervalMin = CredStore.syncIntervalMin
                if (intervalMin <= 0) return false
                val last = CredStore.raw.getLong("last_autosync_at", 0L)
                if (System.currentTimeMillis() - last < intervalMin * 60_000L) return false
                val cal = java.util.Calendar.getInstance()
                val xnm = if (cal.get(java.util.Calendar.MONTH) + 1 >= 8)
                    cal.get(java.util.Calendar.YEAR).toString()
                else (cal.get(java.util.Calendar.YEAR) - 1).toString()
                val tt = instance.fetchTimetable(xnm, "3")
                val uiJson = buildJsonObject {
                    put("slots", JsonArray(tt.slots.map { sl ->
                        buildJsonObject {
                            put("courseName", sl.courseName)
                            put("teacher", sl.teacher)
                            put("classroom", sl.classroom)
                            put("weekday", sl.weekday)
                            put("start", sl.startPeriod)
                            put("end", sl.endPeriod)
                            put("weeks", JsonArray(sl.weeks.map { kotlinx.serialization.json.JsonPrimitive(it) }))
                            put("rawZcd", sl.rawZcd)
                        }
                    }))
                }.toString()
                CredStore.timetableCache = uiJson
                CredStore.timetableCacheAt = System.currentTimeMillis()
                CredStore.raw.edit()
                    .putLong("last_autosync_at", System.currentTimeMillis()).apply()
                true
            } catch (_: Exception) {
                false
            }
        }
        /** 单例客户端，保持 cookie 会话 */
        val instance = ZfClient()
        val cas = CasClient()
        val cx = CxClient()
        val yxy = YxyClient()
        val qz = QzClient()
        val ujing = UjingClient()
        private var updater: UpdateChecker? = null
    }

    private fun reply(cb: String, json: String) {
        web.post {
            web.evaluateJavascript("window.__api && window.__api('$cb', $json)", null)
        }
    }

    /** 统一包装：把 payload 塞进 {"ok":true,...} */
    private fun okReply(cb: String, payload: String) =
        reply(cb, """{"ok":true,"data":$payload}""")

    private fun errReply(cb: String, msg: String, kind: String = "error") {
        val q = JsonPrimitive(msg).toString()   // 正确转义
        reply(cb, """{"ok":false,"kind":"$kind","error":$q}""")
    }

    @JavascriptInterface
    fun api(path: String, body: String, cb: String) {
        scope.launch {
            try {
                val payload: String = withContext(io) {
                    when (path) {
                        "/status" -> statusJson()
                        "/bind" -> bind(body)
                        "/webloginDone" -> { webloginActivate(); statusJson() }
                        "/unbind" -> { CredStore.clearZfOnly(); instance.setCookie(""); statusJson() }
                        "/timetable" -> timetable(body)
                        "/grades" -> grades(body)
                        "/exams" -> exams(body)
                        "/sync" -> syncAll()
                        "/autoSync" -> autoSync()
                        "/msgSettings" -> msgSettings(body)
                        "/zfSendSms" -> zfSendSms(body)
                        "/zfLoginBySms" -> zfLoginBySms(body)
                        "/updateWidgetData" -> updateWidgetData(body)
                        "/customCourses" -> customCourses(body)
                        "/saveSettings" -> saveSettings(body)
                        "/cxStatus" -> cxStatusJson()
                        "/cxUnbind" -> { CredStore.cxCookie = null; CredStore.cxPassword = null; cx.setCookie(""); cxStatusJson() }
                        "/cxBind" -> cxBind(body)
                        "/cxSendSms" -> cxSendSms(body)
                        "/cxBindSms" -> cxBindSms(body)
                        "/cxWorks" -> cxWorks(body)
                        "/yxyStatus" -> yxyStatusJson()
                        "/yxyCache" -> yxyCacheJson()
                        "/yxySendSms" -> yxySendSms(body)
                        "/yxyLoginByCode" -> yxyLoginByCode(body)
                        "/yxyLogout" -> yxyLogout()
                        "/yxyBalance" -> yxyBalance(body)
                        "/yxyAreas" -> yxyAreas()
                        "/yxyBuildings" -> yxyBuildings(body)
                        "/yxyFloors" -> yxyFloors(body)
                        "/yxyRooms" -> yxyRooms(body)
                        "/yxyRoomBalance" -> yxyRoomBalance(body)
                        "/yxyPickRoom" -> yxyPickRoom(body)
                        "/yxyClearRoom" -> { CredStore.yxyRoom = null; yxyStatusJson() }
                        "/qzStatus" -> qzStatusJson()
                        "/qzSendSms" -> qzSendSms(body)
                        "/qzBind" -> qzBind(body)
                        "/qzBindPwd" -> qzBindPwd(body)
                        "/qzUnbind" -> { CredStore.qzSession = null; qz.setSession(null); statusAllJson() }
                        "/qzBills" -> qzBills(body)
                        "/qzCache" -> qzCacheJson()
                        "/ujingStatus" -> ujingStatusJson()
                        "/ujingSendSms" -> ujingSendSms(body)
                        "/ujingLogin" -> ujingLogin(body)
                        "/ujingUnbind" -> { CredStore.ujingToken = null; CredStore.ujingPhone = null; ujing.setToken(null); ujingStatusJson() }
                        "/ujingWaterStats" -> ujingWaterStats(body)
                        "/updCheck" -> updCheck()
                        "/updCheckRemote" -> updCheckRemote(body)
                        "/updDownload" -> updDownload()
                        "/updProgress" -> updProgress(body)
                        "/updInstall" -> updInstall()
                        else -> throw IllegalArgumentException("未知接口 $path")
                    }
                }
                okReply(cb, payload)
            } catch (e: ZfClient.ZfException) {
                errReply(cb, e.message ?: "请求失败", e.kind.name.lowercase())
            } catch (e: CxClient.CxException) {
                errReply(cb, e.message ?: "学习通请求失败", e.kind.name.lowercase())
            } catch (e: YxyClient.YxyException) {
                errReply(cb, e.message ?: "水电查询失败", e.kind.name.lowercase())
            } catch (e: QzClient.QzException) {
                errReply(cb, e.message ?: "趣智请求失败", e.kind.name.lowercase())
            } catch (e: IllegalArgumentException) {
                errReply(cb, e.message ?: "参数错误", "arg")
            } catch (e: Exception) {
                errReply(cb, e.message ?: "未知错误")
            }
        }
    }

    // ---------------- 各接口实现 ----------------

    private fun statusJson(): String {
        // 从课表缓存里取学生信息（姓名/班级），解绑后就没了
        var name = ""
        var className = ""
        runCatching {
            val cached = CredStore.timetableCache
            if (cached != null) {
                val o = Json.parseToJsonElement(cached).jsonObject
                val stu = o["student"]?.jsonObject
                name = (stu?.get("name") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull ?: ""
                className = (stu?.get("className") as? kotlinx.serialization.json.JsonPrimitive)
                    ?.contentOrNull ?: ""
            }
        }
        return buildJsonObject {
            put("bound", CredStore.isBound())
            put("xh", CredStore.username ?: "")
            put("name", name)
            put("className", className)
            put("termStart", CredStore.termStart ?: "")
            put("termConfirmed", CredStore.termConfirmed)
            put("termWeeks", CredStore.termWeeks)
            put("ttAt", CredStore.timetableCacheAt)
            put("gradesAt", CredStore.gradesCacheAt)
            put("examsAt", CredStore.examsCacheAt)
        }.toString()
    }

    /** 公开入口：网页登录 Cookie 激活（WebLoginLauncher 调用） */
    fun webloginActivatePublic(cookie: String) {
        CredStore.zfCookie = cookie
        webloginActivate()
    }

    /** 网页登录返回后的激活：把 WebView 存的 cookie 灌进原生客户端并验证 */
    internal fun webloginActivate(): com.hzu.campus.data.Timetable {
        val cookie = CredStore.zfCookie
        if (cookie.isNullOrBlank()) {
            throw ZfClient.ZfException(ZfClient.ZfException.Kind.AUTH, "网页登录没有留下会话")
        }
        instance.setCookie(cookie)
        // 用 cookie 直接拉一次课表验证会话；成功即视为绑定完成
        val tt = instance.fetchTimetable(currentXnm(), currentXqm())
        CredStore.zfCookieAt = System.currentTimeMillis()
        if (CredStore.username.isNullOrBlank() && tt.student.xh.isNotBlank()) {
            CredStore.username = tt.student.xh
        }
        // 激活成功后同步写缓存（网页绑定路径不走 /sync，这里补上）
        val uiJson = fetchTimetableUi(JsonObject(emptyMap()))
        CredStore.timetableCache = uiJson.toString()
        CredStore.timetableCacheAt = System.currentTimeMillis()
        grades("{\"refresh\":true}")
        exams("{\"refresh\":true}")
        return tt
    }

    private fun bind(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val u = o["username"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        val p = o["password"]?.jsonPrimitive?.contentOrNull ?: ""
        if (u.isBlank() || p.isBlank()) {
            throw ZfClient.ZfException(ZfClient.ZfException.Kind.AUTH, "学号和密码不能为空")
        }

        instance.login(u, p)
        CredStore.username = u
        CredStore.password = p
        CredStore.zfCookie = instance.dumpCookie()
        CredStore.zfCookieAt = System.currentTimeMillis()
        return statusJson()
    }

    private fun ensureSession() {
        if (!CredStore.isBound()) {
            throw ZfClient.ZfException(ZfClient.ZfException.Kind.AUTH, "还没绑定学号")
        }
        CredStore.zfCookie?.takeIf { it.isNotBlank() }?.let { instance.setCookie(it) }
    }

    /** 会话失效时自动用存的密码重登一次（仅一次，避免锁号） */
    private fun <T> withRelogin(block: () -> T): T {
        return try {
            block()
        } catch (e: ZfClient.ZfException) {
            if (e.kind == ZfClient.ZfException.Kind.AUTH) {
                val u = CredStore.username
                val p = CredStore.password
                if (!u.isNullOrBlank() && !p.isNullOrBlank()) {
                    instance.login(u, p)
                    CredStore.zfCookie = instance.dumpCookie()
                    CredStore.zfCookieAt = System.currentTimeMillis()
                    block()
                } else throw e
            } else throw e
        }
    }

    internal fun timetable(body: String): String {
        val o: JsonObject = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.timetableCache?.let { com.hzu.campus.data.CourseData.official(it).toString() }
        if (!refresh && cached != null) {
            return cached.dropLast(1) + ",\"cachedAt\":" + CredStore.timetableCacheAt + "}"
        }
        val uiJson = fetchTimetableUi(o)
        CredStore.timetableCache = uiJson.toString()
        CredStore.timetableCacheAt = System.currentTimeMillis()
        com.hzu.campus.ui.TodayWidget.updateAll(ctx)
        return uiJson.toString().dropLast(1) + ",\"cachedAt\":" + CredStore.timetableCacheAt + "}"
    }

    private fun fetchTimetableUi(o: JsonObject): JsonObject = withRelogin {
        ensureSession()
        val xnm: String = o["xnm"]?.jsonPrimitive?.contentOrNull ?: currentXnm()
        val xqm: String = o["xqm"]?.jsonPrimitive?.contentOrNull ?: currentXqm()
        val tt = instance.fetchTimetable(xnm, xqm)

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
        uiJson
    }

    internal fun grades(body: String): String {
        val o = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.gradesCache
        if (!refresh && cached != null) {
            return cached.dropLast(1) + ",\"cachedAt\":" + CredStore.gradesCacheAt + "}"
        }
        val json = withRelogin {
            ensureSession()
            val g = instance.fetchGrades()
            buildJsonObject {
                put("totalCredit", g.totalCredit)
                put("gpa", String.format(Locale.CHINA, "%.2f", g.weightedGpa))
                put("items", JsonArray(g.items.map { i ->
                    buildJsonObject {
                        put("courseName", i.courseName)
                        put("credit", i.credit)
                        put("score", i.score)
                        put("gpa", i.gpa)
                        put("teacher", i.teacher)
                        put("examType", i.examType)
                        put("year", i.year)
                        put("term", i.term)
                        put("category", i.category)
                    }
                }))
            }.toString()
        }
        CredStore.gradesCache = json
        CredStore.gradesCacheAt = System.currentTimeMillis()
        return json.dropLast(1) + ",\"cachedAt\":" + CredStore.gradesCacheAt + "}"
    }

    internal fun exams(body: String): String {
        val o = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.examsCache
        if (!refresh && cached != null) {
            return cached.dropLast(1) + ",\"cachedAt\":" + CredStore.examsCacheAt + "}"
        }
        val json = withRelogin {
            ensureSession()
            val list = instance.fetchExams()
            buildJsonObject {
                put("items", JsonArray(list.map { e ->
                    buildJsonObject {
                        put("courseName", e.courseName)
                        put("date", e.date)
                        put("startTime", e.startTime)
                        put("endTime", e.endTime)
                        put("classroom", e.classroom)
                        put("seat", e.seat)
                        put("session", e.session)
                    }
                }))
            }.toString()
        }
        CredStore.examsCache = json
        CredStore.examsCacheAt = System.currentTimeMillis()
        return json.dropLast(1) + ",\"cachedAt\":" + CredStore.examsCacheAt + "}"
    }

    /** 一键同步：课表+成绩+考试 全部落缓存；课表内部会顺带刷新桌面小组件 */
    private fun syncAll(): String {
        val tt = timetable("{\"refresh\":true}")
        val g = grades("{\"refresh\":true}")
        val e = exams("{\"refresh\":true}")
        return buildJsonObject {
            put("timetableAt", CredStore.timetableCacheAt)
            put("gradesAt", CredStore.gradesCacheAt)
            put("examsAt", CredStore.examsCacheAt)
        }.toString()
    }

    /**
     * 每日自动同步：每天第一次打开 App 时静默执行一次。
     * 任何一步失败都吞掉（返回 synced:false），绝不打断启动体验；
     * 失败后不清日期标记，下次打开会再试。
     */
        /**
     * 自动同步（消息设置驱动）：
     *   syncIntervalMin = 0 → 每天首次打开同步一次（旧行为）
     *   30/60/360 → 按分钟间隔同步
     * 另：绑定教务后 B 端 /sync 仍是手动全量。
     */
    /** 教务验证码登录①：拉 CAS 登录页解析 lt/execution 并发码，暂存上下文 */
    private fun zfSendSms(body: String): String {
        val phone = Json.parseToJsonElement(body).jsonObject["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.length != 11) throw IllegalArgumentException("请输入 11 位手机号")
        val page = instance.fetchCasLoginPage()
        val lt = Regex("name=.lt. value=.([^\"]+)").find(page)?.groupValues?.get(1) ?: ""
        val ex = Regex("name=.execution. value=.([^\"]+)").find(page)?.groupValues?.get(1) ?: "e1s1"
        if (lt.isBlank()) throw ZfClient.ZfException(ZfClient.ZfException.Kind.PARSE, "CAS 登录页结构异常")
        CredStore.raw.edit()
            .putString("zf_sms_lt", lt)
            .putString("zf_sms_ex", ex)
            .putString("zf_sms_phone", phone).apply()
        val ok = instance.sendCasSms(phone)
        return """{"sent":$ok}"""
    }

    /** 教务验证码登录②：提交 CAS 表单 → 教务会话 → 学号回填 → 全量同步 */
    private fun zfLoginBySms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val code = o["code"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (code.isBlank()) throw IllegalArgumentException("验证码不能为空")
        val lt = CredStore.raw.getString("zf_sms_lt", null) ?: throw IllegalArgumentException("请先获取验证码")
        val ex = CredStore.raw.getString("zf_sms_ex", null) ?: "e1s1"
        val phone = CredStore.raw.getString("zf_sms_phone", null) ?: throw IllegalArgumentException("请先获取验证码")
        val casCookie = CredStore.raw.getString("zf_sms_cascookie", null) ?: ""
        val ok = instance.loginByCasSms(phone, code, lt, ex, casCookie)
        if (!ok) throw ZfClient.ZfException(ZfClient.ZfException.Kind.AUTH, "验证码错误或已过期")
        val tt = instance.fetchTimetable(currentXnm(), currentXqm())
        if (CredStore.username.isNullOrBlank() && tt.student.xh.isNotBlank()) {
            CredStore.username = tt.student.xh
        }
        CredStore.zfCookie = instance.dumpCookie()
        CredStore.zfCookieAt = System.currentTimeMillis()
        val uiJson = fetchTimetableUi(JsonObject(emptyMap()))
        CredStore.timetableCache = uiJson.toString()
        CredStore.timetableCacheAt = System.currentTimeMillis()
        grades("{\"refresh\":true}")
        exams("{\"refresh\":true}")
        return statusJson()
    }

    private fun autoSync(): String {
        if (!CredStore.isBound()) {
            return """{"synced":false,"reason":"unbound"}"""
        }
        val intervalMin = CredStore.syncIntervalMin
        if (intervalMin > 0) {
            val last = CredStore.raw.getLong("last_autosync_at", 0L)
            val elapsed = System.currentTimeMillis() - last
            if (elapsed < intervalMin * 60_000L) {
                return """{"synced":false,"reason":"interval"}"""
            }
        } else {
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                .format(java.util.Date())
            if (CredStore.lastAutoSyncDay == today) {
                return """{"synced":false,"reason":"already"}"""
            }
        }
        return try {
            syncAll()
            CredStore.raw.edit()
                .putLong("last_autosync_at", System.currentTimeMillis()).apply()
            if (intervalMin <= 0) {
                CredStore.lastAutoSyncDay = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
                    .format(java.util.Date())
            }
            """{"synced":true}"""
        } catch (_: Exception) {
            // 网络不通/会话失效都不标记，下次打开再试
            """{"synced":false,"reason":"error"}"""
        }
    }


    /** Persist custom courses separately; even an empty array must replace old rows. */
    private fun updateWidgetData(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val custom = o["customSlots"]?.jsonArray ?: throw IllegalArgumentException("缺少自定义课程列表")
        val normalized = JsonArray(custom.map { e ->
            val row = e.jsonObject
            JsonObject(row + mapOf("custom" to JsonPrimitive(true),
                "id" to (row["id"] ?: JsonPrimitive(UUID.randomUUID().toString()))))
        })
        require(com.hzu.campus.data.CourseData.parse(buildJsonObject { put("slots", normalized) }.toString()).size == normalized.size) {
            "自定义课程的星期、节次或周次无效"
        }
        CredStore.customCourses = normalized.toString()
        com.hzu.campus.ui.TodayWidget.updateAll(ctx)
        com.hzu.campus.ui.NextClassWidget.updateAll(ctx)
        return """{"saved":true}"""
    }

    private fun customCourses(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        if (CredStore.customCourses == null) {
            updateWidgetData(buildJsonObject { put("customSlots", o["legacy"] ?: JsonArray(emptyList())) }.toString())
        }
        return CredStore.customCourses ?: "[]"
    }

    /** 消息设置：同步间隔 + 上课提醒提前分钟（读+写一体） */
    private fun msgSettings(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        o["syncIntervalMin"]?.jsonPrimitive?.intOrNull?.let {
            if (it == 0 || it == 30 || it == 60 || it == 360) CredStore.syncIntervalMin = it
        }
        o["reminderLeadMin"]?.jsonPrimitive?.intOrNull?.let {
            if (it in listOf(5, 10, 15, 20, 30)) CredStore.reminderLeadMin = it
        }
        return buildJsonObject {
            put("syncIntervalMin", CredStore.syncIntervalMin)
            put("reminderLeadMin", CredStore.reminderLeadMin)
        }.toString()
    }

    // ---------------- 学习通（只读） ----------------

    private fun cxStatusJson(): String = buildJsonObject {
        put("bound", CredStore.isCxBound())
        put("at", CredStore.cxCookieAt)
    }.toString()

    /** 学习通密码直登（航院通同款） */
    /** 打开滑块验证页（发码在 WebView 内完成） */
    private fun cxSendSms(body: String): String {
        val phone = Json.parseToJsonElement(body).jsonObject["phone"]?.jsonPrimitive?.contentOrNull ?: ""
        if (phone.isBlank()) throw IllegalArgumentException("手机号不能为空")
        val i = android.content.Intent(ctx, com.hzu.campus.ui.CxSmsActivity::class.java)
        i.putExtra("phone", phone)
        ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        return "{opened:true}"
    }

    /** 短信验证码登录绑定 */
    private fun cxBindSms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        val code = o["smsCode"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.isBlank() || code.isBlank()) {
            throw CxClient.CxException(CxClient.CxException.Kind.AUTH, "手机号和验证码都要填")
        }
        val ok = cx.loginBySms(phone, code)
        if (ok) {
            CredStore.cxUsername = phone
            CredStore.cxPassword = null   // 短信登录没有密码
            CredStore.cxCookie = cx.dumpCookie()
            CredStore.cxCookieAt = System.currentTimeMillis()
        }
        return buildJsonObject {
            put("bound", ok)
            put("phone", phone)
        }.toString()
    }

    private fun cxBind(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        val pwd = o["password"]?.jsonPrimitive?.contentOrNull ?: ""
        if (phone.isBlank() || pwd.isBlank()) {
            throw IllegalArgumentException("手机号和密码都要填")
        }
        val ok = cx.login(phone, pwd)
        if (ok) {
            CredStore.cxUsername = phone
            CredStore.cxPassword = pwd
            CredStore.cxCookie = cx.dumpCookie()
            CredStore.cxCookieAt = System.currentTimeMillis()
        }
        return buildJsonObject { put("bound", ok) }.toString()
    }

    private fun cxWorks(body: String): String {
        val o = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.raw.getString("cx_works_cache", null)
        if (!refresh && !cached.isNullOrBlank()) return cached
        if (!CredStore.isCxBound()) {
            throw CxClient.CxException(CxClient.CxException.Kind.AUTH, "还没登录学习通")
        }
        // 密码直登方案：优先用存的账密静默重登（会话被顶/过期都能自愈）
        val user = CredStore.cxUsername
        val pwd = CredStore.cxPassword
        if (!user.isNullOrBlank() && !pwd.isNullOrBlank()) {
            try {
                cx.login(user, pwd)
                CredStore.cxCookie = cx.dumpCookie()
                CredStore.cxCookieAt = System.currentTimeMillis()
            } catch (e: CxClient.CxException) {
                if (e.kind == CxClient.CxException.Kind.AUTH ||
                    e.kind == CxClient.CxException.Kind.RATE_LIMIT) throw e
                // 网络问题继续用旧 cookie 试
            }
        } else {
            CredStore.cxCookie?.takeIf { it.isNotBlank() }?.let { cx.setCookie(it) }
        }

        // 三层降级（航院通同款）：taskmsg → 收件箱 → 逐课扫描
        val works = try {
            cx.fetchWorksAll()
        } catch (e: CxClient.CxException) {
            if (e.kind == CxClient.CxException.Kind.AUTH ||
                e.kind == CxClient.CxException.Kind.RATE_LIMIT) throw e
            emptyList<CxClient.WorkItem>()
        }

        return buildJsonObject {
            put("source", "works")
            put("courseCount", works.size)
            put("items", JsonArray(works.map { w ->
                buildJsonObject {
                    put("course", w.courseName)
                    put("title", w.title)
                    put("status", w.status)
                    put("raw", w.raw)
                }
            }))
        }.also { r -> CredStore.raw.edit()
            .putString("cx_works_cache", r.toString())
            .putLong("cx_works_at", System.currentTimeMillis()).apply() }
            .toString()
    }

    // ---------------- U净（饮水用水统计） ----------------

    private fun ujingStatusJson(): String = buildJsonObject {
        put("bound", CredStore.isUjingBound())
        put("phone", CredStore.ujingPhone ?: "")
    }.toString()

    /** 发送U净短信验证码 */
    private fun ujingSendSms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.length != 11) throw IllegalArgumentException("请输入 11 位手机号")
        ujing.sendCaptcha(phone)
        CredStore.raw.edit().putString("ujing_sms_phone", phone).apply()
        return buildJsonObject { put("sent", true) }.toString()
    }

    /** 验证码登录 → JWT 持久化 */
    private fun ujingLogin(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val code = o["code"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (code.isBlank()) throw IllegalArgumentException("验证码不能为空")
        val phone = CredStore.raw.getString("ujing_sms_phone", null)
            ?: throw IllegalArgumentException("请先获取验证码")

        val token = ujing.login(phone, code)
        CredStore.ujingToken = token
        CredStore.ujingPhone = phone
        CredStore.raw.edit().remove("ujing_sms_phone").apply()
        return buildJsonObject { put("bound", true); put("phone", phone) }.toString()
    }

    /**
     * 饮水统计（今日/本周/本月 + 当月订单列表）。
     * 缓存 10 分钟：服务页卡片和明细页共用；refresh=true 强制联网。
     */
    private fun ujingWaterStats(body: String): String {
        val o: JsonObject = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.raw.getString("ujing_stats_cache", null)
        val cachedAt = CredStore.raw.getLong("ujing_stats_at", 0L)
        val fresh = cached != null && System.currentTimeMillis() - cachedAt < 10 * 60 * 1000
        if (!refresh && fresh) return cached ?: "{}"

        if (!CredStore.isUjingBound()) {
            throw UjingClient.UjingException(UjingClient.UjingException.Kind.AUTH, "还没登录U净")
        }
        ujing.setToken(CredStore.ujingToken)
        val s = ujing.waterStats()

        val json = buildJsonObject {
            put("today", buildJsonObject {
                put("liters", "%.2f".format(s.todayLiters))
                put("count", s.todayCount)
                put("money", "%.2f".format(s.todayMoney))
            })
            put("week", buildJsonObject {
                put("liters", "%.2f".format(s.weekLiters))
                put("count", s.weekCount)
                put("money", "%.2f".format(s.weekMoney))
            })
            put("month", buildJsonObject {
                put("liters", "%.2f".format(s.monthLiters))
                put("count", s.monthCount)
                put("money", "%.2f".format(s.monthMoney))
            })
            put("items", JsonArray(s.orders.map { w ->
                buildJsonObject {
                    put("orderId", w.orderId)
                    put("time", w.time)
                    put("money", "%.2f".format(w.money))
                    put("liters", "%.2f".format(w.liters))
                    put("status", w.statusText)
                    put("device", w.deviceName)
                }
            }))
            put("cachedAt", System.currentTimeMillis())
        }.toString()
        CredStore.raw.edit()
            .putString("ujing_stats_cache", json)
            .putLong("ujing_stats_at", System.currentTimeMillis()).apply()
        return json
    }

    // ---------------- 应用内检查更新 ----------------

    private fun updater(): UpdateChecker {
        return updater ?: UpdateChecker(ctx.applicationContext).also { updater = it }
    }

    /** 检查更新：有新版返回清单信息；已是最新/网络失败都以 JSON 标记返回（不抛，让前端统一处理） */
    private fun updCheck(): String {
        return try {
            val info = updater().check()
            updateInfoJson(info)
        } catch (e: UpdateChecker.UpdateException) {
            if (e.kind == UpdateChecker.UpdateException.Kind.UP_TO_DATE) """{"upToDate":true}"""
            else """{"jsFallback":true}"""
        }
    }

    /** JS fetch 到的清单文本 → 解析并比较。已是最新返回 {"upToDate":true}，有新版返回清单信息 */
    private fun updCheckRemote(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val text = o["text"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("缺少清单文本")
        val info = updater().parseManifestText(text)
            ?: throw UpdateChecker.UpdateException(UpdateChecker.UpdateException.Kind.PARSE, "清单格式不对")
        val localCode = ctx.packageManager.getPackageInfo(ctx.packageName, 0).let {
            if (android.os.Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else it.versionCode
        }
        if (info.code <= localCode) return """{"upToDate":true}"""
        return updateInfoJson(info)
    }

    private fun updateInfoJson(info: UpdateChecker.UpdateInfo): String = buildJsonObject {
        put("version", info.version)
        put("code", info.code)
        put("notes", JsonArray(info.notes.map { JsonPrimitive(it) }))
    }.toString()

    /** 发起下载，返回任务 id */
    private fun updDownload(): String {
        val info = updater().check()
        val id = updater().enqueueDownload(info)
        return buildJsonObject { put("id", id) }.toString()
    }

    /** 查询下载进度：0~100 / -1 无进度 / -2 失败 */
    private fun updProgress(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val id = o["id"]?.jsonPrimitive?.longOrNull ?: throw IllegalArgumentException("缺少 id")
        return buildJsonObject { put("progress", updater().downloadProgress(id)) }.toString()
    }

    /** 校验 + 拉起安装器 */
    private fun updInstall(): String {
        val ok = updater().verifyAndInstall()
        return buildJsonObject {
            put("ok", ok)
            if (!ok) put("fallback", updater().downloadUrlFallback())
        }.toString()
    }

    // ---------------- 易校园（水电余额） ----------------

    private fun yxyStatusJson(): String = buildJsonObject {
        put("bound", CredStore.isYxyBound() || CredStore.isYxyLoginBound())
        put("loginBound", CredStore.isYxyLoginBound())
        put("phone", CredStore.yxyPhone ?: "")
        put("at", CredStore.yxyCookieAt)
    }.toString()

    private fun yxyCacheJson(): String = buildJsonObject {
        val j = CredStore.raw.getString("yxy_balance_cache", null)
        put("json", j ?: "")
    }.toString()

    /**
     * 会话保障，三级策略：
     *   ① 协议登录态（ymId+deviceId）→ 静默续期 + OAuth 换 shiroJID（自动、无感）
     *   ② 仅有 shiroJID（旧抓包方式）→ 直接注入
     *   ③ 都没有 → 引导登录
     */
    private fun ensureYxy() {
        if (CredStore.isYxyLoginBound()) {
            // 静默续期 + 换 shiroJID（一次会话内做一次就够，靠 cookieJar 内存态）
            yxy.fullLogin(
                YxyClient.LoginSession(
                    ymId = CredStore.yxyYmId ?: "",
                    token = CredStore.yxyToken ?: "",
                    deviceId = CredStore.yxyDeviceId!!,
                    phone = CredStore.yxyPhone ?: ""
                )
            )
            return
        }
        if (CredStore.isYxyBound()) {
            yxy.setShiroJid(CredStore.yxyCookie!!)
            return
        }
        throw YxyClient.YxyException(YxyClient.YxyException.Kind.AUTH, "还没登录易校园")
    }

    /** 发送短信验证码（协议登录第一步） */
    private fun yxySendSms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.isBlank()) throw IllegalArgumentException("手机号不能为空")

        val deviceId = CredStore.yxyDeviceId ?: UUID.randomUUID().toString().uppercase()
        val (st, level) = yxy.getSecurityToken(deviceId)
        yxy.sendLoginSms(deviceId, st, phone)

        // 中间态暂存（securityToken 短时有效，验证码回来时要用）
        CredStore.raw.edit()
            .putString("yxy_sms_st", st)
            .putString("yxy_sms_device", deviceId)
            .putString("yxy_sms_phone", phone)
            .putLong("yxy_sms_at", System.currentTimeMillis())
            .apply()

        return buildJsonObject {
            put("sent", true)
            put("needCaptcha", level > 0)
        }.toString()
    }

    /** 短信验证码登录（协议登录第二步）：拿 ymId+token → OAuth → shiroJID → 存储 */
    private fun yxyLoginByCode(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val code = o["code"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (code.isBlank()) throw IllegalArgumentException("验证码不能为空")

        val deviceId = CredStore.raw.getString("yxy_sms_device", null)
            ?: throw YxyClient.YxyException(YxyClient.YxyException.Kind.AUTH, "请先获取验证码")
        val phone = CredStore.raw.getString("yxy_sms_phone", null) ?: ""

        val session = yxy.loginByCode(deviceId, phone, code)
        val shiroJid = yxy.exchangeShiroJid(session)

        // 持久化协议登录态（以后静默续期，无需再抓包/再登录）
        CredStore.yxyYmId = session.ymId
        CredStore.yxyToken = session.token
        CredStore.yxyDeviceId = session.deviceId
        CredStore.yxyPhone = phone
        CredStore.yxyCookie = shiroJid
        CredStore.yxyCookieAt = System.currentTimeMillis()
        // 清理短信中间态
        CredStore.raw.edit().remove("yxy_sms_st").remove("yxy_sms_device").remove("yxy_sms_phone").apply()

        return buildJsonObject {
            put("bound", true)
            put("ymId", session.ymId)
            put("phone", phone)
        }.toString()
    }

    /** 退出易校园登录 */
    private fun yxyLogout(): String {
        CredStore.yxyYmId = null
        CredStore.yxyToken = null
        CredStore.yxyDeviceId = null
        CredStore.yxyPhone = null
        CredStore.yxyCookie = null
        CredStore.yxyCookieAt = 0L
        return yxyStatusJson()
    }

    /** 手动选寝目标（存过就用它），否则 null */
    private fun pickedRoom(): YxyClient.Room? {
        val raw = CredStore.yxyRoom ?: return null
        return runCatching {
            val o = Json.parseToJsonElement(raw).jsonObject
            YxyClient.Room(
                areaId = o["areaId"]?.jsonPrimitive?.contentOrNull ?: "",
                buildingCode = o["buildingCode"]?.jsonPrimitive?.contentOrNull ?: "",
                floorCode = o["floorCode"]?.jsonPrimitive?.contentOrNull ?: "",
                roomCode = o["roomCode"]?.jsonPrimitive?.contentOrNull ?: "",
                label = o["label"]?.jsonPrimitive?.contentOrNull ?: "",
                schoolName = o["schoolName"]?.jsonPrimitive?.contentOrNull ?: ""
            )
        }.getOrNull()
    }

    private fun yxyBalance(body: String): String {
        val o: JsonObject = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val cached = CredStore.raw.getString("yxy_balance_cache", null)
        if (!refresh && !cached.isNullOrBlank()) return cached
        ensureYxy()

        // 查询目标优先级：请求参数显式指定 > 手动选寝 > 账号绑定房间
        // 三个来源都没有时，不再抛错，而是返回 needRoom=true 让前端引导选寝
        var noRoom = false
        val room = o["roomId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { rid ->
            // roomId = "areaId|buildingCode|floorCode|roomCode|label"
            val parts = rid.split("|")
            if (parts.size < 4) throw IllegalArgumentException("roomId 格式错误")
            YxyClient.Room(parts[0], parts[1], parts[2], parts[3],
                parts.getOrNull(4) ?: "", "")
        } ?: pickedRoom()
        ?: run {
            val rooms = yxy.fetchRooms()
            if (rooms.isEmpty()) {
                noRoom = true
                null
            } else rooms.first()
        }

        if (noRoom) {
            return buildJsonObject {
                put("needRoom", true)
                put("message", "凭证已生效。请点下方「查其他寝室」选择你的寝室，或直接输入寝室编码查询")
            }.toString()
        }

        val bal = yxy.fetchBalance(room!!)

        return buildJsonObject {
            put("roomName", bal.roomName)
            put("total", bal.totalSurplus)
            put("items", JsonArray(bal.items.map { i ->
                buildJsonObject {
                    put("name", i.name)
                    put("mdtype", i.mdtype)
                    put("surplus", i.surplus)
                    i.amount?.let { put("amount", it) }
                    i.roomStatus?.let { put("status", it) }
                }
            }))
            put("manual", pickedRoom() != null)
            put("needRoom", false)
            put("hasUsage", true)
        }.also { r -> CredStore.raw.edit()
            .putString("yxy_balance_cache", r.toString())
            .putLong("yxy_balance_at", System.currentTimeMillis()).apply() }
            .toString()
    }

    // ---------------- 手动选寝：校区→楼栋→楼层→寝室 ----------------

    private fun yxyAreas(): String {
        ensureYxy()
        val areas = yxy.fetchAreas()
        return buildJsonObject {
            put("items", JsonArray(areas.map { a ->
                buildJsonObject {
                    put("areaId", a.areaId); put("name", a.name)
                }
            }))
        }.toString()
    }

    private fun yxyBuildings(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val areaId = o["areaId"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 areaId")
        ensureYxy()
        val rows = yxy.fetchBuildings(areaId)
        return buildJsonObject {
            put("items", JsonArray(rows.map { b ->
                buildJsonObject { put("code", b.code); put("name", b.name) }
            }))
        }.toString()
    }

    private fun yxyFloors(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val areaId = o["areaId"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 areaId")
        val buildingCode = o["buildingCode"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 buildingCode")
        ensureYxy()
        val rows = yxy.fetchFloors(areaId, buildingCode)
        return buildJsonObject {
            put("items", JsonArray(rows.map { f ->
                buildJsonObject { put("code", f.code); put("name", f.name) }
            }))
        }.toString()
    }

    private fun yxyRooms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val areaId = o["areaId"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 areaId")
        val buildingCode = o["buildingCode"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 buildingCode")
        val floorCode = o["floorCode"]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("缺少 floorCode")
        ensureYxy()
        val rows = yxy.fetchRoomsIn(areaId, buildingCode, floorCode)
        return buildJsonObject {
            put("items", JsonArray(rows.map { r ->
                buildJsonObject { put("code", r.code); put("name", r.name) }
            }))
        }.toString()
    }

    /** 按寝室号直查余额（不落盘，用于「先看看再选」/「手动输入编码」） */
    private fun yxyRoomBalance(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull ?: ""
        ensureYxy()
        // areaId 允许缺省（手动输入编码模式）：校区列表实测只有一个，自动补全
        val areaId = s("areaId").ifBlank {
            yxy.fetchAreas().firstOrNull()?.areaId
                ?: throw YxyClient.YxyException(YxyClient.YxyException.Kind.NO_DATA, "查不到校区信息")
        }
        val buildingCode = s("buildingCode").ifBlank { throw IllegalArgumentException("缺少楼栋编码") }
        val floorCode = s("floorCode").ifBlank { throw IllegalArgumentException("缺少楼层编码") }
        val roomCode = s("roomCode").ifBlank { throw IllegalArgumentException("缺少寝室编码") }
        val room = YxyClient.Room(areaId, buildingCode, floorCode, roomCode, "", "")
        val bal = yxy.fetchBalance(room)
        return buildJsonObject {
            put("roomName", bal.roomName)
            put("total", bal.totalSurplus)
            put("items", JsonArray(bal.items.map { i ->
                buildJsonObject {
                    put("name", i.name)
                    put("mdtype", i.mdtype)
                    put("surplus", i.surplus)
                    i.amount?.let { put("amount", it) }
                    i.roomStatus?.let { put("status", it) }
                }
            }))
            put("roomId", listOf(areaId, buildingCode, floorCode, roomCode, bal.roomName).joinToString("|"))
        }.toString()
    }

    /** 保存手动选寝目标 */
    private fun yxyPickRoom(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull ?: ""
        ensureYxy()
        val areaId = s("areaId").ifBlank {
            yxy.fetchAreas().firstOrNull()?.areaId
                ?: throw YxyClient.YxyException(YxyClient.YxyException.Kind.NO_DATA, "查不到校区信息")
        }
        val buildingCode = s("buildingCode").ifBlank { throw IllegalArgumentException("缺少楼栋编码") }
        val floorCode = s("floorCode").ifBlank { throw IllegalArgumentException("缺少楼层编码") }
        val roomCode = s("roomCode").ifBlank { throw IllegalArgumentException("缺少寝室编码") }
        val room = YxyClient.Room(areaId, buildingCode, floorCode, roomCode, "", "")
        // 先验证能查到数据再落盘
        val bal = yxy.fetchBalance(room)
        CredStore.yxyRoom = buildJsonObject {
            put("areaId", areaId)
            put("buildingCode", buildingCode)
            put("floorCode", floorCode)
            put("roomCode", roomCode)
            put("label", bal.roomName)
        }.toString()
        return buildJsonObject {
            put("picked", true)
            put("roomName", bal.roomName)
        }.toString()
    }

    // ---------------- 趣智校园（只读：余额 + 账单） ----------------

    private fun qzStatusJson(): String = buildJsonObject {
        put("bound", CredStore.isQzBound())
        put("phone", CredStore.qzPhone ?: "")
    }.toString()

    private fun qzCacheJson(): String = buildJsonObject {
        val j = CredStore.raw.getString("qz_bills_cache", null)
        put("json", j ?: "")
    }.toString()

    /** 所有绑定状态的合并视图，供「我的」页刷新 */
    private fun statusAllJson(): String = buildJsonObject {
        put("zf", CredStore.isBound())
        put("cx", CredStore.isCxBound())
        put("yxy", CredStore.isYxyBound())
        put("qz", CredStore.isQzBound())
    }.toString()

    /** 发送趣智短信验证码 */
    private fun qzSendSms(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.isBlank()) throw IllegalArgumentException("手机号不能为空")
        val ok = qz.sendSmsCode(phone)
        return buildJsonObject {
            put("sent", ok)
        }.toString()
    }

    /** 短信验证码绑定 */
    private fun qzBind(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        val sms = o["smsCode"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        if (phone.isBlank() || sms.isBlank()) {
            throw IllegalArgumentException("手机号和验证码都要填")
        }
        val s = qz.loginWithSms(phone, sms)
        CredStore.qzSession = qz.dumpSession()
        CredStore.qzPhone = phone
        return buildJsonObject {
            put("name", s.name)
            put("bound", true)
        }.toString()
    }

    /** 密码绑定（备用入口） */
    private fun qzBindPwd(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val phone = o["phone"]?.jsonPrimitive?.contentOrNull?.trim() ?: ""
        val pwd = o["password"]?.jsonPrimitive?.contentOrNull ?: ""
        if (phone.isBlank() || pwd.isBlank()) {
            throw IllegalArgumentException("手机号和密码都要填")
        }
        val s = qz.login(phone, pwd)
        CredStore.qzSession = qz.dumpSession()
        CredStore.qzPhone = phone
        return buildJsonObject {
            put("name", s.name)
            put("bound", true)
        }.toString()
    }

    private fun qzBills(body: String): String {
        val o = if (body.isBlank()) JsonObject(emptyMap())
        else Json.parseToJsonElement(body).jsonObject
        val refresh = o["refresh"]?.jsonPrimitive?.booleanOrNull ?: false
        val month = o["month"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        // 指定月份的查询不走缓存（缓存只存默认的当前月汇总）
        if (month != null) {
            if (!CredStore.isQzBound()) {
                throw QzClient.QzException(QzClient.QzException.Kind.AUTH, "还没绑定趣智")
            }
            if (qz.getSession() == null) {
                CredStore.qzSession?.let { qz.restoreSession(it) }
            }
        }
        val cached = CredStore.raw.getString("qz_bills_cache", null)
        if (!refresh && month == null && !cached.isNullOrBlank()) return cached
        if (!CredStore.isQzBound()) {
            throw QzClient.QzException(QzClient.QzException.Kind.AUTH, "还没绑定趣智")
        }
        if (qz.getSession() == null) {
            CredStore.qzSession?.let { qz.restoreSession(it) }
        }
        val w = qz.wallet()
        val card = qz.campusCard()
        if (month != null) {
            // 指定月份：直接返回该月明细
            val bills = qz.bills(month)
            return buildJsonObject {
                put("wallet", qz.wallet().money)
                put("items", JsonArray(bills.map { b ->
                    buildJsonObject {
                        put("date", b.date); put("money", b.money); put("desc", b.desc)
                    }
                }))
            }.toString()
        }
        val report = qz.recentBills()

        return buildJsonObject {
            put("wallet", w.money)
            put("campusCard", card)   // 可能为 null（未签约免密）
            put("phone", CredStore.qzPhone ?: "")   // 供界面显示「尾号 xxxx」
            put("thisMonth", buildJsonObject {
                put("label", report.thisMonthLabel)
                put("sum", report.thisMonthSum)
            })
            put("lastMonth", buildJsonObject {
                put("label", report.lastMonthLabel)
                put("sum", report.lastMonthSum)
            })
            put("last", buildJsonObject {
                put("time", report.lastTime)      // "yyyy-MM-dd HH:mm:ss"，空串=近期没用过
                put("money", report.lastMoney)    // 元（字符串）
            })
            put("week", buildJsonObject {
                put("sum", report.weekSum)
                put("count", report.weekCount)
            })
            put("items", JsonArray((report.thisMonth + report.lastMonth).map { b ->
                buildJsonObject {
                    put("date", b.date)
                    put("money", b.money)
                    put("desc", b.desc)
                }
            }))
        }.also { r -> CredStore.raw.edit()
            .putString("qz_bills_cache", r.toString())
            .putLong("qz_bills_at", System.currentTimeMillis()).apply() }
            .toString()
    }

    private fun saveSettings(body: String): String {
        val o = Json.parseToJsonElement(body).jsonObject
        val date = o["termStart"]?.jsonPrimitive?.contentOrNull ?: ""
        val weeks = o["termWeeks"]?.jsonPrimitive?.intOrNull ?: CredStore.termWeeks
        require(weeks in 1..30) { "周数要在 1 到 30 之间" }
        val monday = com.hzu.campus.data.TermCalendar.monday(date)
        CredStore.termStart = monday
        CredStore.termWeeks = weeks
        CredStore.termConfirmed = true
        com.hzu.campus.ui.TodayWidget.updateAll(ctx)
        com.hzu.campus.ui.NextClassWidget.updateAll(ctx)
        return statusJson()
    }

    private fun currentXnm(): String {
        val cal = Calendar.getInstance()
        val y = cal.get(Calendar.YEAR)
        return if (cal.get(Calendar.MONTH) + 1 >= 8) y.toString() else (y - 1).toString()
    }

    /** 本周周一，yyyy-MM-dd */
    private fun mondayOfThisWeek(): String {
        val cal = Calendar.getInstance()
        // Calendar.MONDAY = 2；把「本周第几天」换算成 ISO 的 1..7
        val isoDow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SUNDAY -> 7
            else -> cal.get(Calendar.DAY_OF_WEEK) - 1
        }
        cal.add(Calendar.DAY_OF_MONTH, -(isoDow - 1))
        return String.format(
            Locale.CHINA, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun currentXqm(): String {
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.MONTH) + 1
        return if (m >= 8 || m <= 1) "3" else "12"
    }
}
