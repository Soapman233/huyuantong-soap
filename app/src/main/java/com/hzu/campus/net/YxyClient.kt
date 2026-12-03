package com.hzu.campus.net

import kotlinx.serialization.json.*
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 易校园（云马智慧）寝室水电查询 + App 登录协议模拟。
 *
 * 🔴 重要事实（实测 2026-11-26/27，湖州学院新校园真实凭证验证通过）：
 *   1. 业务接口鉴权：Cookie 里的 shiroJID（queryBind / queryISIMSRoomSurplus 实测
 *      纯 form + Cookie 即可，无需 ymId）。
 *   2. 登录协议（DumpTime/yxy + FoskyTech/e-campus-login 逆向，本机已实测打通）：
 *      compus.xiaofubao.com
 *        /common/security/token          → securityToken(56字节) + level(0=无图形码)
 *        /compus/user/sendLoginVerificationCode → 发短信（需 appSecurityToken）
 *        /login/doLoginByVerificationCode → 短信登录，返回 {id(=ymId), token, ...}
 *        /login/getPublicKey             → RSA 公钥（密码登录用）
 *        /login/doLoginByPwd             → 密码登录（仅限同 deviceId）
 *        /login/doLoginBySilent          → 静默续期（ymId+deviceId 绑定即鉴权）
 *      auth.xiaofubao.com /authoriz/getCodeV2 → OAuth code（ymId → 302 Location）
 *        application /app/login/getUser4Authorize → code 换 shiroJID Cookie
 *   3. appSecurityToken 生成：securityToken 前16字节=AES key，32字节起=密文；
 *      解密得 t，拼 "deviceId|YUNMA_APP|t|ts|ver" 双重 MD5 后再 AES 加密。
 *   4. 业务接口未登录返回 {"statusCode":204,...}（HTTP 200 里藏错误码）。
 */
class YxyClient {

    companion object {
        private const val APP_HOST = "https://application.xiaofubao.com"
        private const val COMPUS = "https://compus.xiaofubao.com"
        private const val AUTH_HOST = "https://auth.xiaofubao.com"

        private const val APP_VERSION = "640"
        private const val APP_ALL_VERSION = "6.5.2"
        private const val PLATFORM = "YUNMA_APP"
        private const val CLIENT_ID = "65l2o68kessyp8e"

        private fun ua(deviceId: String) =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                    "Version/4.0 Chrome/131.0.6778.135 Mobile Safari/537.36 ZJYXYwebviewbroswer " +
                    "ZJYXYAndroid tourCustomer/yunmaapp.NET/$APP_ALL_VERSION/$deviceId"

        /** 易校园 H5 登录入口 */
        const val LOGIN_URL = "https://h5.xiaofubao.com/login"
    }


    private val cookieJar = MemoryCookieJar()

    private val http = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 登录会话状态：ymId + token + deviceId（首次登录后持久化，可静默续期） */
    data class LoginSession(
        val ymId: String,
        val token: String,
        val deviceId: String,
        val phone: String
    )

    /** 登录流程的中间状态（UI 分步用） */
    data class SmsLoginContext(
        val deviceId: String,
        val securityToken: String,
        val level: Int,
        val phone: String
    )

    class YxyException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, NO_DATA, SMS_LIMIT, WRONG_CODE }
    }

    /** 保存用户手动粘贴的 shiroJID（规范化成 Cookie 格式）——兼容旧绑定方式 */
    fun setShiroJid(jid: String) {
        val v = jid.trim().removePrefix("shiroJID=").removePrefix("shirojid=").trim()
        require(v.isNotBlank()) { "shiroJID 不能为空" }
        cookieJar.setRaw("shiroJID=$v", "xiaofubao.com")
    }
    fun dumpCookie(): String = cookieJar.dump()

    private fun postRaw(path: String, form: Map<String, String>, deviceId: String? = null): String {
        val fb = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val req = Request.Builder().url(path)
            .header("User-Agent", ua(deviceId ?: "00000000-0000-0000-0000-000000000000"))
            .header("X-Requested-With", "cn.com.yunma.school.app")
            .header("Referer", "https://h5.xiaofubao.com/")
            .post(fb).build()

        val resp = try {
            http.newCall(req).execute()
        } catch (e: Exception) {
            throw YxyException(YxyException.Kind.NETWORK, "网络不通：请检查网络", e)
        }
        return resp.use { it.body?.string() ?: "" }
    }

    /** 统一的 JSON 检查：HTTP 200 里可能藏着 statusCode=204「请重新登录」 */
    private fun check(j: JsonObject?) {
        if (j == null) throw YxyException(YxyException.Kind.NETWORK, "返回内容无法解析")
        val code = (j["statusCode"] as? JsonPrimitive)?.contentOrNull
        val success = (j["success"] as? JsonPrimitive)?.booleanOrNull
        val msg = (j["message"] as? JsonPrimitive)?.contentOrNull ?: ""

        if (code == "204" || msg.contains("登录")) {
            throw YxyException(YxyException.Kind.AUTH, "易校园登录已过期，请重新登录")
        }
        if (success == false && code != "0" && code != "200") {
            throw YxyException(YxyException.Kind.NETWORK, msg.ifBlank { "查询失败" })
        }
    }

    private fun parse(text: String): JsonObject =
        runCatching { Json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw YxyException(YxyException.Kind.NETWORK, "返回内容无法解析") }

    // ================= App 登录协议（2026-11-27 本机实测打通） =================
    //
    // 流程：getSecurityToken → [level>0 时图形码] → sendSms → loginByCode
    //       → LoginSession{ymId, token, deviceId} → OAuth → shiroJID → 业务接口
    // 之后每次启动用 doLoginBySilent 静默续期（ymId+deviceId 绑定即鉴权），无需再抓包。

    private fun md5hex(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * 计算 appSecurityToken（协议核心，逆向自官方 App）：
     * securityToken[0..16) = AES-128-ECB key；securityToken[32..] = base64 密文；
     * 解密出 t，拼 "deviceId|YUNMA_APP|t|ts|6.5.2" → 双重 MD5 大写 → 拼回再 AES 加密。
     */
    private fun appSecurityToken(securityToken: String, deviceId: String): String {
        require(securityToken.length == 56) { "securityToken 长度异常" }
        val key = SecretKeySpec(securityToken.substring(0, 16).toByteArray(Charsets.UTF_8), "AES")
        val cipherText = requireNotNull(securityToken.substring(32).decodeBase64()) { "Invalid security token encoding" }.toByteArray()

        val decryptor = Cipher.getInstance("AES/ECB/NoPadding")
        decryptor.init(Cipher.DECRYPT_MODE, key)
        val padded = decryptor.doFinal(cipherText)
        // 去 PKCS7 padding
        val padLen = padded.last().toInt()
        val t = String(padded, 0, padded.size - padLen, Charsets.US_ASCII)

        val ts = System.currentTimeMillis() / 1000
        val stage1 = "$deviceId|$PLATFORM|$t|$ts|$APP_ALL_VERSION"
        val h1 = md5hex(stage1).uppercase()
        val h2 = md5hex(h1).uppercase()
        val stage3 = "$stage1|$h2"

        val padderLen = 16 - (stage3.length % 16)
        val paddedText = stage3 + CharArray(padderLen) { padderLen.toChar() }.concatToString()

        val encryptor = Cipher.getInstance("AES/ECB/NoPadding")
        encryptor.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = encryptor.doFinal(paddedText.toByteArray(Charsets.UTF_8))
        return encrypted.toByteString().base64()
    }

    /** 第一步：获取 securityToken（level=0 时无需图形验证码） */
    fun getSecurityToken(deviceId: String): Pair<String, Int> {
        val text = postRaw(
            COMPUS + "/common/security/token",
            mapOf(
                "appVersion" to APP_VERSION, "deviceId" to deviceId,
                "platform" to PLATFORM, "sceneCode" to "app_user_login",
                "schoolCode" to "", "testAccount" to "1", "token" to ""
            ),
            deviceId
        )
        val j = parse(text)
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) {
            throw YxyException(YxyException.Kind.NETWORK,
                j.str2("message")?.ifBlank { null } ?: "获取安全令牌失败")
        }
        val d = j["data"]?.jsonObjectOrNull()
            ?: throw YxyException(YxyException.Kind.NETWORK, "安全令牌返回为空")
        val st = d.str2("securityToken") ?: throw YxyException(YxyException.Kind.NETWORK, "securityToken 缺失")
        val level = d["level"]?.jsonPrimitive?.intOrNull ?: 0
        return st to level
    }

    /** 获取图形验证码（level>0 时），返回 base64 图片数据（不含 data:image 前缀） */
    fun getCaptchaImage(deviceId: String, securityToken: String): String {
        val text = postRaw(
            COMPUS + "/common/security/imageCaptcha",
            mapOf(
                "appVersion" to APP_VERSION, "deviceId" to deviceId,
                "platform" to PLATFORM, "securityToken" to securityToken,
                "schoolCode" to "", "testAccount" to "1", "token" to ""
            ),
            deviceId
        )
        val j = parse(text)
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) {
            throw YxyException(YxyException.Kind.NETWORK, j.str2("message") ?: "获取图形验证码失败")
        }
        val b64 = j["data"]?.jsonPrimitive?.contentOrNull
            ?: throw YxyException(YxyException.Kind.NETWORK, "图形验证码为空")
        return b64.removePrefix("data:image/jpeg;base64,")
    }

    /** 第二步：发送短信验证码。返回 userExists（账号是否存在）。 */
    fun sendLoginSms(deviceId: String, securityToken: String, phone: String, captcha: String? = null): Boolean {
        val ast = appSecurityToken(securityToken, deviceId)
        val form = mutableMapOf(
            "appVersion" to APP_VERSION, "deviceId" to deviceId,
            "platform" to PLATFORM, "securityToken" to securityToken,
            "appSecurityToken" to ast, "mobilePhone" to phone,
            "sendCount" to "1", "schoolCode" to "", "testAccount" to "1", "token" to ""
        )
        captcha?.takeIf { it.isNotBlank() }?.let { form["imageCaptchaValue"] = it }

        val text = postRaw(COMPUS + "/compus/user/sendLoginVerificationCode", form, deviceId)
        val j = parse(text)
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) {
            val code = j["statusCode"]?.jsonPrimitive?.intOrNull ?: 0
            val msg = j.str2("message") ?: ""
            when {
                code == 203 && msg.contains("频繁") || msg.contains("太快") || msg.contains("流控") ->
                    throw YxyException(YxyException.Kind.SMS_LIMIT, "发送太频繁，请稍后再试")
                code == 203 && msg.contains("验证码") && msg.contains("错误") ->
                    throw YxyException(YxyException.Kind.WRONG_CODE, "图形验证码错误")
                code == 203 && msg.contains("手机") ->
                    throw YxyException(YxyException.Kind.WRONG_CODE, "手机号格式不正确")
                else -> throw YxyException(YxyException.Kind.NETWORK, msg.ifBlank { "发送验证码失败" })
            }
        }
        return j["data"]?.jsonObjectOrNull()?.str2("userExists") == "true"
    }

    /** 第三步：短信验证码登录。返回 LoginSession（ymId+token+deviceId）。 */
    fun loginByCode(deviceId: String, phone: String, code: String): LoginSession {
        val text = postRaw(
            COMPUS + "/login/doLoginByVerificationCode",
            mapOf(
                "appVersion" to APP_VERSION, "appAllVersion" to APP_ALL_VERSION,
                "appPlatform" to "ANDROID", "brand" to "XIAOMI",
                "clientId" to CLIENT_ID, "deviceId" to deviceId,
                "platform" to PLATFORM, "mobilePhone" to phone,
                "verificationCode" to code, "mobileType" to "Android for arm64",
                "osType" to "ANDROID", "osVersion" to "14",
                "invitationCode" to "", "schoolCode" to "", "testAccount" to "1", "token" to ""
            ),
            deviceId
        )
        val j = parse(text)
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) {
            val msg = j.str2("message") ?: ""
            if (msg.contains("验证码") && (msg.contains("错误") || msg.contains("过期") || msg.contains("失效"))) {
                throw YxyException(YxyException.Kind.WRONG_CODE, "短信验证码错误或已过期")
            }
            throw YxyException(YxyException.Kind.AUTH, msg.ifBlank { "登录失败" })
        }
        val d = j["data"]?.jsonObjectOrNull()
            ?: throw YxyException(YxyException.Kind.NETWORK, "登录返回为空")
        val ymId = d.str2("id") ?: throw YxyException(YxyException.Kind.NETWORK, "登录返回缺少 id(ymId)")
        val token = d.str2("token") ?: ""
        return LoginSession(ymId = ymId, token = token, deviceId = deviceId, phone = phone)
    }

    /** 静默续期：ymId + deviceId 绑定即鉴权，token 过期也能换新的。 */
    fun silentLogin(deviceId: String, ymId: String, token: String?): LoginSession {
        val text = postRaw(
            COMPUS + "/login/doLoginBySilent",
            mapOf(
                "appVersion" to APP_VERSION, "appAllVersion" to APP_ALL_VERSION,
                "appPlatform" to "ANDROID", "brand" to "XIAOMI",
                "clientId" to CLIENT_ID, "deviceId" to deviceId,
                "platform" to PLATFORM, "mobilePhone" to "", "ymId" to ymId,
                "mobileType" to "Android for arm64", "osType" to "ANDROID", "osVersion" to "14",
                "invitationCode" to "", "schoolCode" to "", "testAccount" to "1",
                "token" to (token ?: md5hex(UUID.randomUUID().toString()))
            ),
            deviceId
        )
        val j = parse(text)
        if (j["success"]?.jsonPrimitive?.booleanOrNull != true) {
            throw YxyException(YxyException.Kind.AUTH, "登录已过期，请重新登录")
        }
        val d = j["data"]?.jsonObjectOrNull()
            ?: throw YxyException(YxyException.Kind.NETWORK, "静默登录返回为空")
        val id = d.str2("id") ?: ymId
        val tk = d.str2("token") ?: token ?: ""
        return LoginSession(ymId = id, token = tk, deviceId = deviceId, phone = d.str2("mobilePhone") ?: "")
    }

    /**
     * OAuth 换 shiroJID：ymId → auth/getCodeV2(302 Location 的 ymCode) →
     * application/getUser4Authorize → Set-Cookie 里的 shiroJID。
     * 成功后业务接口即可正常调用。
     */
    fun exchangeShiroJid(session: LoginSession): String {
        val noRedirectClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        // 1. 拿 OAuth code
        val oauthUrl = "$AUTH_HOST/authoriz/getCodeV2?bindSkip=1&authType=2" +
                "&appid=1810181825222034" +
                "&callbackUrl=" + java.net.URLEncoder.encode("$APP_HOST/", "UTF-8") +
                "&unionid=" + session.ymId
        val req1 = Request.Builder().url(oauthUrl)
            .header("User-Agent", ua(session.deviceId))
            .header("X-Requested-With", "cn.com.yunma.school.app")
            .get().build()
        val loc = try {
            noRedirectClient.newCall(req1).execute().use { resp ->
                if (!resp.isRedirect) {
                    throw YxyException(YxyException.Kind.AUTH, "OAuth 授权失败（账号可能未注册易校园）")
                }
                resp.header("Location")
                    ?: throw YxyException(YxyException.Kind.AUTH, "OAuth 未返回跳转地址")
            }
        } catch (e: YxyException) {
            throw e
        } catch (e: Exception) {
            throw YxyException(YxyException.Kind.NETWORK, "网络异常", e)
        }
        val code = Regex("[?&]ymCode=([0-9a-fA-F]+)").find(loc)?.groupValues?.elementAtOrNull(1)
            ?: throw YxyException(YxyException.Kind.AUTH, "OAuth 返回缺少 ymCode")

        // 2. code 换 shiroJID（从 Set-Cookie 抓）
        val req2 = Request.Builder().url(APP_HOST + "/app/login/getUser4Authorize")
            .header("User-Agent", ua(session.deviceId))
            .header("X-Requested-With", "cn.com.yunma.school.app")
            .post(FormBody.Builder().add("code", code).build())
            .build()
        val shiroJid = noRedirectClient.newCall(req2).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            val cookieHeader = resp.header("Set-Cookie")
            val fromCookie = cookieHeader
                ?.split(";")?.firstOrNull { it.trim().startsWith("shiroJID=") }
                ?.substringAfter("shiroJID=")?.trim()
            // 有些部署把 shiroJID 放在响应体里兜底
            val fromBody = Regex("\"shiroJID\"\\s*:\\s*\"([0-9a-fA-F-]{8,})\"").find(body)
                ?.groupValues?.getOrNull(1)
            fromCookie ?: fromBody
                ?: throw YxyException(YxyException.Kind.AUTH, "授权成功但未拿到会话凭证（shiroJID）")
        }

        // 3. 注入业务 CookieJar
        cookieJar.setRaw("shiroJID=$shiroJid", "xiaofubao.com")
        return shiroJid
    }

    /**
     * 一键完整登录：静默续期 → OAuth 换 shiroJID → 可直接查询。
     * 失败时抛 AUTH，由 UI 引导重新走短信登录。
     */
    fun fullLogin(session: LoginSession): String {
        val renewed = runCatching { silentLogin(session.deviceId, session.ymId, session.token) }
            .getOrElse { session }
        return exchangeShiroJid(renewed)
    }

    private fun JsonObject.str2(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }


    // ---------------- 查询 ----------------

    /** 查出账号绑定的房间。一次绑定多个房间时取第一个。 */
    fun fetchRooms(): List<Room> {
        val text = postRaw(APP_HOST + "/app/electric/queryBind", mapOf("bindType" to "3"))
        val j = parse(text)
        check(j)

        val rows = j["data"]?.let { d ->
            when (d) {
                is JsonArray -> d
                is JsonObject -> d["rows"]?.jsonArray ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }
        } ?: JsonArray(emptyList())

        return rows.mapNotNull { r ->
            val o = r.jsonObjectOrNull() ?: return@mapNotNull null
            Room(
                areaId = o.str("areaId") ?: "",
                buildingCode = o.str("buildingCode") ?: "",
                floorCode = o.str("floorCode") ?: "",
                roomCode = o.str("roomCode") ?: "",
                label = o.str("roomName")
                    ?: listOfNotNull(o.str("buildingName"), o.str("roomName")).joinToString(" "),
                schoolName = o.str("schoolName") ?: ""
            )
        }
    }

    // ---------------- 手动选寝：校区 → 楼栋 → 楼层 → 寝室 ----------------
    // 实测（2026-11-26，湖州学院）：四级链路均需登录态，无 Cookie 一律 204。
    // queryArea 必须传空参数体（type=1 反而返回 0 行）；
    // 返回行里校区 ID 的字段名是 id（不是 areaId）。

    /** 校区列表（湖州学院只有一个：新校园） */
    fun fetchAreas(): List<Area> {
        val text = postRaw(APP_HOST + "/app/electric/queryArea", emptyMap())
        val j = parse(text)
        check(j)
        return (j["rows"]?.jsonArray ?: JsonArray(emptyList())).mapNotNull { r ->
            val o = r.jsonObjectOrNull() ?: return@mapNotNull null
            Area(
                areaId = o.str("id") ?: o.str("areaId") ?: "",
                name = o.str("areaName") ?: "",
                schoolCode = o.str("schoolCode") ?: ""
            )
        }
    }

    /** 楼栋列表（实测 6 栋：01~06） */
    fun fetchBuildings(areaId: String): List<Named> {
        val text = postRaw(APP_HOST + "/app/electric/queryBuilding", mapOf("areaId" to areaId))
        val j = parse(text)
        check(j)
        return (j["rows"]?.jsonArray ?: JsonArray(emptyList())).mapNotNull { r ->
            val o = r.jsonObjectOrNull() ?: return@mapNotNull null
            Named(code = o.str("buildingCode") ?: "", name = o.str("buildingName") ?: "")
        }
    }

    /** 楼层列表（code 形如 0205 = 2号楼5层） */
    fun fetchFloors(areaId: String, buildingCode: String): List<Named> {
        val text = postRaw(
            APP_HOST + "/app/electric/queryFloor",
            mapOf("areaId" to areaId, "buildingCode" to buildingCode)
        )
        val j = parse(text)
        check(j)
        return (j["rows"]?.jsonArray ?: JsonArray(emptyList())).mapNotNull { r ->
            val o = r.jsonObjectOrNull() ?: return@mapNotNull null
            Named(code = o.str("floorCode") ?: "", name = o.str("floorName") ?: "")
        }
    }

    /** 寝室列表（code 六位：楼栋2位+楼层2位+室号2位） */
    fun fetchRoomsIn(areaId: String, buildingCode: String, floorCode: String): List<Named> {
        val text = postRaw(
            APP_HOST + "/app/electric/queryRoom",
            mapOf("areaId" to areaId, "buildingCode" to buildingCode, "floorCode" to floorCode)
        )
        val j = parse(text)
        check(j)
        return (j["rows"]?.jsonArray ?: JsonArray(emptyList())).mapNotNull { r ->
            val o = r.jsonObjectOrNull() ?: return@mapNotNull null
            Named(code = o.str("roomCode") ?: "", name = o.str("roomName") ?: "")
        }
    }

    /** 查余额（含用量：电=度 水=吨，展示用 totalSurplus） */
    fun fetchBalance(room: Room): Balance {
        val text = postRaw(
            APP_HOST + "/app/electric/queryISIMSRoomSurplus",
            mapOf(
                "areaId" to room.areaId,
                "buildingCode" to room.buildingCode,
                "floorCode" to room.floorCode,
                "roomCode" to room.roomCode
            )
        )
        val j = parse(text)
        check(j)

        val data = j["data"]?.jsonObjectOrNull()
            ?: throw YxyException(YxyException.Kind.NO_DATA, "这个房间没有查到电费数据")

        val surplusList = data["surplusList"]?.jsonArray ?: JsonArray(emptyList())
        val items = surplusList.mapNotNull { s ->
            val o = s.jsonObjectOrNull() ?: return@mapNotNull null
            MeterItem(
                mdtype = o.str("mdtype") ?: "",
                name = o.str("mdname") ?: "电费",
                // 展示用 totalSurplus：水表的 surplus 可为负（已超补贴的部分）
                surplus = o.str("totalSurplus") ?: o.str("surplus") ?: "--",
                amount = o.str("amount"),
                roomStatus = o.str("roomStatus")
            )
        }

        return Balance(
            roomName = data.str("displayRoomName") ?: room.label,
            totalSurplus = data.str("totalSocAmount") ?: data.str("surplus") ?: "--",
            items = items
        )
    }

    // ---------------- 模型 ----------------

    data class Room(
        val areaId: String,
        val buildingCode: String,
        val floorCode: String,
        val roomCode: String,
        val label: String,
        val schoolName: String
    )

    data class Area(val areaId: String, val name: String, val schoolCode: String)

    data class Named(val code: String, val name: String)

    data class MeterItem(
        val mdtype: String,       // 10404=电表 11202=水表
        val name: String,         // mdname：照明用电 / 冷水
        val surplus: String,      // totalSurplus 优先：真实剩余量（电=度 水=吨）
        val amount: String?,      // 剩余金额
        val roomStatus: String?   // 正常用电 / 未用电
    )

    data class Balance(
        val roomName: String,
        val totalSurplus: String,
        val items: List<MeterItem>
    )
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject

private fun JsonObject.str(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
