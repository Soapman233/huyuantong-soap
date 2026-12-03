package com.hzu.campus.net

import kotlinx.serialization.json.*
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.*
import java.util.concurrent.TimeUnit

/**
 * U净（美的系校园饮水/洗衣平台）客户端 —— 只读：饮水订单统计。
 *
 * 协议来源（公开逆向 + 2026-11-27 真实抓包验证）：
 *   - funcfang/U-Clean-Reserve：登录协议（GET captcha 发短信 → POST login 拿 JWT）
 *   - jalenzz/liteU docs/spec.md：通用订单接口 /orders/history（分页）
 *   - 用户 HttpCanary 抓包：饮水订单详情 POST /api/v1/app/water/waterOrderDetail
 *     {"orderId":123} → data{hotWaterML, warmWaterML, domesticHotML, payPrice,
 *     hotWaterUnitPrice:0.3, orderStatus:50, orderType:8, createAt:"...Z"}（br 压缩）
 *
 * 鉴权：Authorization: Bearer <JWT>；实测 exp 有效期约 4 个月，多端共存不挤号。
 * 401 = token 失效 → 引导重新登录。
 *
 * 水量：详情接口有真实毫升（三表求和）；详情失败时按「金额 ÷ 0.3 元/L」反推兜底。
 */
class UjingClient {

    companion object {
        private const val BASE = "https://phoenix.ujing.online"

        /** 业务接口 WebView UA（真实抓包值，App 内 H5 页面发的请求） */
        private const val UA = "Mozilla/5.0 (Linux; Android 13; M2104K10AC Build/TP1A.220624.014; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/137.0.7151.115 " +
                "Mobile Safari/537.36/ujing"

        /** 登录链路 UA（U-Clean-Reserve 验证的 iOS App 形态） */
        private const val LOGIN_UA = "U jing/2.4.3 (iPhone; iOS 17.3; Scale/3.00)"

        private const val X_APP_CODE = "CA"           // 业务接口真实抓包值
        private const val X_APP_VERSION = "1.1.6"

        /** 饮水订单详情（实测：POST {"orderId":123} → hotWaterML 等字段） */
        private const val WATER_DETAIL = "$BASE/api/v1/app/water/waterOrderDetail"

        /** 湖州学院饮水费率（元/L），金额反推水量兜底用；实测 0.3 */
        const val PRICE_PER_LITER = 0.3
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    class UjingException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, PARSE }
    }

    private var token: String? = null

    fun setToken(t: String?) { token = t?.takeIf { it.isNotBlank() } }

    // ---------------- 登录 ----------------

    /** 发送短信验证码。AFS_SWITCH_OFF 参数绕过图形验证码（U-Clean-Reserve 实测）。
     *  登录链路用 iOS 客户端头（U-Clean-Reserve 验证过的形态）。 */
    fun sendCaptcha(mobile: String) {
        val url = "$BASE/api/v1/captcha?mobile=$mobile&sessionId=AFS_SWITCH_OFF" +
                "&sig=AFS_SWITCH_OFF&token=AFS_SWITCH_OFF&type=1"
        val req = Request.Builder().url(url)
            .header("User-Agent", LOGIN_UA)
            .header("x-app-code", "ZI")
            .header("x-app-version", "2.4.3")
            .header("x-mobile-brand", "apple")
            .header("x-mobile-model", "iPhone14,5")
            .header("x-user-geo", "-180.000000,-180.000000")
            .get().build()
        val j = execJson(req)
        if (j["code"]?.jsonPrimitive?.intOrNull != 0) {
            throw UjingException(UjingException.Kind.NETWORK,
                j.str("message") ?: "验证码发送失败")
        }
    }

    /** 短信验证码登录 → JWT */
    fun login(mobile: String, captcha: String): String {
        val body = JSONObject().apply {
            put("mobile", mobile)
            put("captcha", captcha)
        }
        val req = jsonPost("$BASE/api/v1/login", body, appCode = "ZI", version = "2.4.3", useLoginUa = true)
        val j = execJson(req)
        if (j["code"]?.jsonPrimitive?.intOrNull != 0) {
            val msg = j.str("message") ?: "登录失败"
            throw UjingException(
                if (msg.contains("验证码")) UjingException.Kind.AUTH else UjingException.Kind.NETWORK,
                msg
            )
        }
        val t = j["data"]?.jsonObjectOrNull()?.str("token")
            ?: throw UjingException(UjingException.Kind.PARSE, "登录返回缺少 token")
        token = t
        return t
    }

    // ---------------- 订单查询 ----------------

    data class WaterOrder(
        val orderId: String,
        val time: Long,          // createAt 毫秒
        val money: Double,       // 实付金额（元）
        var liters: Double,      // 水量（L）：详情回填真实值，失败按费率反推
        val statusText: String,
        val deviceName: String
    )

    data class WaterStats(
        val todayLiters: Double, val todayCount: Int, val todayMoney: Double,
        val weekLiters: Double, val weekCount: Int, val weekMoney: Double,
        val monthLiters: Double, val monthCount: Int, val monthMoney: Double,
        val orders: List<WaterOrder>   // 当月订单（明细页用）
    )

    /**
     * 拉取历史订单并聚合出饮水统计。
     * 策略：从第 1 页向后翻，直到订单时间早于本月 1 号（最多 6 页兜底）。
     * status: 50=已完成 30=进行中 40=待接水（liteU 状态码表），计水量取 30/40/50。
     */
    fun waterStats(): WaterStats {
        val t = token ?: throw UjingException(UjingException.Kind.AUTH, "还没登录U净")

        val cal = java.util.Calendar.getInstance()
        val monthStart = (cal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val weekStart = (cal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.DAY_OF_WEEK, java.util.Calendar.MONDAY)
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val fourMonthsAgo = (cal.clone() as java.util.Calendar).apply {
            add(java.util.Calendar.MONTH, -4)
            set(java.util.Calendar.DAY_OF_MONTH, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val dayStart = (cal.clone() as java.util.Calendar).apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val all = mutableListOf<WaterOrder>()
        // 真实端点（2026-11-27 抓包确认）：
        //   POST /api/v1/app/water/waterOrderList  body {"skip":0,"limit":10}
        //   响应 data[]: id / storeName / payPrice / payment / createAt(ISO UTC)
        var skip = 0
        var reachedOlder = false
        while (skip <= 500 && !reachedOlder) {
            val bodyJson = JSONObject().apply { put("skip", skip); put("limit", 50) }
            val req = Request.Builder()
                .url("$BASE/api/v1/app/water/waterOrderList")
                .header("Authorization", "Bearer $t")
                .header("User-Agent", UA)
                .header("x-app-code", X_APP_CODE)
                .header("x-app-version", X_APP_VERSION)
                .header("Content-Type", "application/json; charset=UTF-8")
                .post(bodyJson.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
                .build()
            val j = execJson(req)
            val code = j["code"]?.jsonPrimitive?.intOrNull ?: -1
            if (code == 401) throw UjingException(UjingException.Kind.AUTH, "登录已过期，请重新登录")
            if (code != 0) throw UjingException(UjingException.Kind.NETWORK, j.str("message") ?: "订单读取失败")

            val rows = j["data"]?.jsonArray ?: JsonArray(emptyList())
            if (rows.isEmpty()) break
            for (r in rows) {
                val o = r.jsonObjectOrNull() ?: continue
                val oid = o.str("id") ?: continue
                // createAt 是 UTC ISO（2026-11-26T09:09:06Z），转本地毫秒
                val timeMs = parseIso(o.str("createAt")) ?: continue
                // 🔴 支持多月查询：拉到 4 个月前为止（服务页只用本月，明细页按月过滤）
                if (timeMs < fourMonthsAgo) { reachedOlder = true; continue }

                val money = o.str("payPrice")?.toDoubleOrNull()
                    ?: o.str("payment")?.toDoubleOrNull() ?: 0.0
                all.add(WaterOrder(
                    orderId = oid,
                    time = timeMs,
                    money = money,
                    liters = 0.0,
                    statusText = "已完成",
                    deviceName = o.str("storeName") ?: "饮水机"
                ))
            }
            if (rows.size < 50) break
            skip += 50
        }

        // 二段：批量查详情拿真实毫升（hotWaterML + warmWaterML + domesticHotML）。
        // 详情接口实测：POST /app/water/waterOrderDetail {"orderId":123}（Bearer JWT）。
        // 免抓包费率兜底：详情失败或字段缺失时按 0.3 元/L 反推。
        for (w in all) {
            val oid = w.orderId.toLongOrNull() ?: continue
            val detail = runCatching { waterOrderDetail(oid, t) }.getOrNull()
            if (detail != null) {
                w.liters = detail
            } else {
                w.liters = w.money / PRICE_PER_LITER
            }
        }

        fun agg(list: List<WaterOrder>): Triple<Double, Int, Double> =
            Triple(list.sumOf { it.liters }, list.size, list.sumOf { it.money })

        val (tL, tC, tM) = agg(all.filter { it.time >= dayStart })
        val (wL, wC, wM) = agg(all.filter { it.time >= weekStart })
        // 本月 = 本月1号起（改为拉4个月全量后必须按月过滤，否则把多月都汇总了）
        val (mL, mC, mM) = agg(all.filter { it.time >= monthStart })

        return WaterStats(tL, tC, tM, wL, wC, wM, mL, mC, mM, all.sortedByDescending { it.time })
    }

    /**
     * 单笔饮水订单详情 → 总升数。
     * 实测字段：hotWaterML / warmWaterML / domesticHotML（毫升），
     * hotWaterUnitPrice=0.3（元/L），payPrice=0.22，orderStatus=50。
     */
    private fun waterOrderDetail(orderId: Long, token: String): Double? {
        val body = JSONObject().apply { put("orderId", orderId) }
        val req = Request.Builder().url(WATER_DETAIL)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", UA)
            .header("x-app-code", X_APP_CODE)
            .header("x-app-version", X_APP_VERSION)
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("Accept-Encoding", "identity")   // 避免 brotli，OkHttp 默认不带 br 即可拿明文
            .post(body.toString().toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .build()
        val j = execJson(req)
        if (j["code"]?.jsonPrimitive?.intOrNull != 0) return null
        val d = j["data"]?.jsonObjectOrNull() ?: return null
        val hot = d["hotWaterML"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val warm = d["warmWaterML"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val dom = d["domesticHotML"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val ml = hot + warm + dom
        return if (ml > 0) ml / 1000.0 else null
    }

    private fun statusText(status: Int) = when (status) {
        30 -> "接水中"; 40 -> "待接水"; 50 -> "取水完成"
        else -> "状态$status"
    }

    /** ISO 8601 时间（"2026-11-26T09:09:06Z" 带时区）→ 毫秒（UTC 转本地） */
    private fun parseIso(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return try {
            // createAt 是 UTC（带 Z），createdAt 是本地展示串 —— 优先解析 ISO UTC
            val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
            fmt.parse(s)?.time
        } catch (_: Exception) { null }
    }

    /** 本地展示时间 "2026.11.26 17:09:06" → 毫秒 */
    private fun parseDot(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        return try {
            java.text.SimpleDateFormat("yyyy.MM.dd HH:mm:ss", java.util.Locale.CHINA).parse(s)?.time
        } catch (_: Exception) { null }
    }

    // ---------------- HTTP 工具 ----------------

    private fun jsonPost(url: String, obj: JSONObject, appCode: String, version: String, useLoginUa: Boolean = false): Request =
        Request.Builder().url(url)
            .header("User-Agent", if (useLoginUa) LOGIN_UA else UA)
            .header("Content-Type", "application/json")
            .header("x-app-code", appCode)
            .header("x-app-version", version)
            .header("x-mobile-brand", "apple")
            .header("x-mobile-model", "iPhone14,5")
            .header("x-user-geo", "-180.000000,-180.000000")
            .post(obj.toString().toRequestBody("application/json".toMediaType()))
            .build()

    private fun execJson(req: Request): JsonObject {
        val resp = try {
            http.newCall(req).execute()
        } catch (e: Exception) {
            throw UjingException(UjingException.Kind.NETWORK, "网络不通：请检查网络", e)
        }
        return resp.use { r ->
            val text = r.body?.string().orEmpty()
            try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: Exception) {
                if (r.code == 401) throw UjingException(UjingException.Kind.AUTH, "登录已过期，请重新登录")
                if (r.code == 405 || text.contains("data-spm") || text.contains("<!doctype", ignoreCase = true)) {
                    // 阿里云 WAF 风控拦截页（HTML）。多为请求过频触发：等几分钟再试即可
                    throw UjingException(UjingException.Kind.NETWORK,
                        "U净服务器风控暂时拦截了请求，请等 3-5 分钟再试；不要频繁点「获取验证码」")
                }
                throw UjingException(UjingException.Kind.PARSE, "返回内容无法解析: ${text.take(80)}", e)
            }
        }
    }

    /** 极简 JSON 对象构造（避免引入额外依赖） */
    private class JSONObject {
        private val map = linkedMapOf<String, Any>()
        fun put(k: String, v: Any) { map[k] = v }
        override fun toString(): String = buildString {
            append("{")
            map.entries.forEachIndexed { i, (k, v) ->
                if (i > 0) append(",")
                append("\"").append(k).append("\":")
                if (v is String) append("\"").append(v).append("\"") else append(v)
            }
            append("}")
        }
    }
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
