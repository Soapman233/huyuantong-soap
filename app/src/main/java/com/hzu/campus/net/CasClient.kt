package com.hzu.campus.net

import kotlinx.serialization.json.*
import okhttp3.*
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 湖州学院统一身份认证（CAS）客户端。
 *
 * 链路（2026-11-26 Python 全链路实测成功，Kotlin 按其行为逐条对齐）：
 *   1. GET  zfjw/sso/jziotlogin → 302 → ca/cas/login?service=...
 *   2. 解析 lt/execution（只取这两个，多余字段会被 CAS 拒绝）
 *   3. 密码 AES-CBC 加密（key/iv 学校前端硬编码）
 *   4. POST ca/cas/login?service=...（表单 action 自带 service 参数）
 *      → CAS 302 → zfjw/sso/jziotlogin?ticket=ST → 教务建会话 → index_initMenu
 *
 * 🔴 三个关键差异（照 Python requests 行为对齐）：
 *   a. POST 的 URL 必须是表单 action 原文（自带 ?service=...）——丢 service 必失败
 *   b. 302 重定向链中 Cookie 跨域传递（ca → zfjw），CookieJar 必须全局罐
 *   c. 成功判定用「重定向链的最后一个 URL」，不是 resp.request.url
 */
class CasClient {

    companion object {
        const val ZF = "https://zfjw.zjhzu.edu.cn"
        const val SSO_ENTRY = "$ZF/sso/jziotlogin"
        const val CAS = "https://ca.zjhzu.edu.cn"

        private val AES_KEY = "key_value_123456".toByteArray()
        private val AES_IV = "0987654321123456".toByteArray()

        private const val UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    /** 🔴 全局 Cookie 罐：CAS→zfjw 的 302 链跨域，必须所有域的 Cookie 都能带上 */
    private val cookieStore = linkedMapOf<String, Cookie>()   // key: name@domain
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .cookieJar(object : CookieJar {
            @Synchronized
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookies.forEach { cookieStore["${it.name}@${it.domain}"] = it }
            }

            @Synchronized
            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                // 🔴 跨域放宽：CAS 链路中 ticket 交换需要把 ca 的会话带到 zfjw。
                //   标准 cookie 策略按域隔离，但统一认证的 ticket 流程依赖
                //   重定向时带上源站会话——requests 的行为就是这样。
                return cookieStore.values.toList()
            }
        })
        .build()

    class CasException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { AUTH, NETWORK, PARSE }
    }

    fun encryptPassword(pwd: String): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(AES_KEY, "AES"),
            IvParameterSpec(AES_IV)
        )
        return cipher.doFinal(pwd.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02X".format(it) }
    }

    private fun parseInputs(html: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        Regex("""<input[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val tag = m.value
            val name = Regex("""name\s*=\s*["']?([A-Za-z0-9_]+)""").find(tag)
                ?.groupValues?.get(1) ?: return@forEach
            val value = Regex("""value\s*=\s*["']?([^"'>]*)""", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.get(1)?.trim() ?: ""
            out[name] = value
        }
        return out
    }

    /** 取重定向链最终 URL（OkHttp 需要沿 previousResponse 链回溯） */
    private fun finalUrl(resp: Response): String {
        var cur: Response? = resp
        while (cur?.priorResponse != null) cur = cur.priorResponse
        return cur?.request?.url?.toString() ?: resp.request.url.toString()
    }

    fun login(username: String, password: String): Boolean {
        cookieStore.clear()

        // 1. SSO 入口 → CAS 登录页
        val casPage = try {
            http.newCall(
                Request.Builder().url(SSO_ENTRY).header("User-Agent", UA).build()
            ).execute().use { it.body?.string() ?: "" }
        } catch (e: Exception) {
            throw CasException(CasException.Kind.NETWORK, "连不上统一认证，请检查网络", e)
        }

        val fields = parseInputs(casPage)
        val lt = fields["lt"] ?: ""
        val execution = fields["execution"] ?: "e1s1"
        if (lt.isBlank()) {
            if (casPage.contains("index_initMenu") || !casPage.contains("cas/login")) return true
            throw CasException(CasException.Kind.PARSE, "认证页结构异常")
        }

        // 2. 表单 action 原文（自带 ?service=...，不可丢弃）
        val action = Regex("""<form[^>]*action=["']([^"']+)""", RegexOption.IGNORE_CASE)
            .find(casPage)?.groupValues?.get(1)?.replace("&amp;", "&") ?: "/cas/login"
        val postUrl = if (action.startsWith("http")) action else CAS + action

        // 3. 提交（Python 版 data 只发这五个字段，多余字段 CAS 会拒）
        val fb = FormBody.Builder()
            .add("username", username)
            .add("password", encryptPassword(password))
            .add("lt", lt)
            .add("execution", execution)
            .add("_eventId", "submit")
            .build()

        val resp = try {
            http.newCall(
                Request.Builder().url(postUrl)
                    .header("User-Agent", UA)
                    .header("Referer", SSO_ENTRY)
                    .post(fb).build()
            ).execute()
        } catch (e: Exception) {
            throw CasException(CasException.Kind.NETWORK, "提交登录失败，请检查网络", e)
        }
        val body = resp.use { it.body?.string() ?: "" }
        val final = finalUrl(resp)

        // 4. 判定
        if (final.contains("index_initMenu") || final.contains("/jwglxt/")) return true

        val msg = Regex("""id="msg"[^>]*>(.*?)</div>""", setOf(RegexOption.DOT_MATCHES_ALL))
            .find(body)?.groupValues?.get(1)
            ?.replace(Regex("<[^>]+>"), "")?.trim()
        if (msg?.contains("验证码") == true) {
            throw CasException(CasException.Kind.AUTH, "统一认证要验证码了，请到网页端登录一次再试")
        }
        throw CasException(CasException.Kind.AUTH, msg?.takeIf { it.isNotBlank() } ?: "账号或密码不对")
    }

    fun dumpCookie(): String =
        cookieStore.values.joinToString("; ") { "${it.name}=${it.value}" }

    fun clear() = cookieStore.clear()
}
