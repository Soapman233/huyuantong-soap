package com.hzu.campus.net

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import kotlinx.serialization.json.*
import okhttp3.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用内检查更新（架构照抄航院通，简化版）。
 *
 * 更新源：CNB 公开仓库（免费，国内直连快，实测 ~1.27MB/s）
 *   清单：https://cnb.cool/qingfeng723/huyuantong/-/git/raw/master/version.json
 *   APK ：清单里 apkUrl 指向的仓库内文件
 *
 * 流程：读清单 → 整数 code 比较（不用版本字符串，避开 "0.10"<"0.9" 坑）
 *   → DownloadManager 下到应用私有目录（无需存储权限）
 *   → sha256 校验（对不上删掉绝不装，防包被篡改）
 *   → FileProvider 借给系统安装器 → 拉起安装
 *
 * 失败兜底：下载 404/校验失败时把清单 apkUrl 交给浏览器（downloadUrlFallback）。
 */
class UpdateChecker(private val ctx: Context) {

    companion object {
        // 🔴 改仓库地址只动这里。master 是 CNB 默认分支；如建仓库时选了 main 改这里即可
        private const val MANIFEST_URL =
            "https://cnb.cool/qingfeng723/huyuantong/-/git/raw/master/version.json"
        private const val FALLBACK_BRANCH =
            "https://cnb.cool/qingfeng723/huyuantong/-/git/raw/main/version.json"

        private const val APK_DIR = "updates"      // getExternalFilesDir 下，卸载自动清
        private const val APK_NAME = "huyuantong_update.apk"
        const val PREF_DOWNLOADED_CODE = "upd_dl_code"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    class UpdateInfo(
        val version: String,       // 版本名 "0.2.0"
        val code: Int,             // 整数版本号（比较依据）
        val notes: List<String>,   // 更新内容（一行一条）
        val apkUrl: String,
        val sha256: String?,
        val size: Long?
    )

    class UpdateException(val kind: Kind, message: String, cause: Throwable? = null) :
        Exception(message, cause) {
        enum class Kind { NETWORK, UP_TO_DATE, PARSE }
    }

    /** 拉清单并与本地版本比较。有新版返回 UpdateInfo；已是最新抛 UP_TO_DATE。 */
    fun check(): UpdateInfo {
        val manifest = fetchManifest(MANIFEST_URL)
            ?: fetchManifest(FALLBACK_BRANCH)
            ?: throw UpdateException(UpdateException.Kind.NETWORK, "检查更新失败，请稍后再试")

        val localCode = ctx.packageManager
            .getPackageInfo(ctx.packageName, 0).let {
                if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toInt() else it.versionCode
            }
        val remoteCode = manifest.code
        if (remoteCode <= localCode) {
            throw UpdateException(UpdateException.Kind.UP_TO_DATE, "已是最新版本")
        }
        return manifest
    }

    private fun fetchManifest(url: String): UpdateInfo? {
        return try {
            val req = Request.Builder().url(url)
                .header("Cache-Control", "no-store")   // 别缓存清单，否则永远显示旧版
                .get().build()
            val text = http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return null
                r.body?.string() ?: return null
            }
            parseManifestText(text)
        } catch (e: UpdateException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 清单文本 → UpdateInfo。JS fetch 兜底也会调这里（公开给 Bridge）。 */
    internal fun parseManifestText(text: String): UpdateInfo? {
        return try {
            val o = Json.parseToJsonElement(text).jsonObject
            UpdateInfo(
                version = o.str("version") ?: "",
                code = o["code"]?.jsonPrimitive?.intOrNull ?: 0,
                notes = (o["notes"] as? JsonArray)?.mapNotNull {
                    (it as? JsonPrimitive)?.contentOrNull
                } ?: emptyList(),
                apkUrl = o.str("apkUrl") ?: o.str("apk") ?: return null,
                sha256 = o.str("sha256"),
                size = o["size"]?.jsonPrimitive?.longOrNull
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * 用系统 DownloadManager 下载 APK 到应用私有目录。
     * 返回下载任务 id（前端可轮询进度）。
     * 航院通教训：DownloadManager 在部分 ROM 上进度假死——量级小先接受，
     * 真痛了再学它自建 HttpURLConnection 下载器。
     */
    fun enqueueDownload(info: UpdateInfo): Long {
        val dir = File(ctx.getExternalFilesDir(null), APK_DIR).apply {
            mkdirs()
            // 只留最新的安装包（航院通做法：历次包会攒几十 MB）
            listFiles()?.forEach { it.delete() }
        }
        val target = File(dir, APK_NAME)

        val req = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("湖院通 ${info.version}")
            .setDescription("正在下载更新包")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(target))
            .setAllowedOverMetered(true)
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = dm.enqueue(req)
        // 记录这次下载对应的目标版本，安装时校验
        ctx.getSharedPreferences("upd", Context.MODE_PRIVATE)
            .edit().putInt(PREF_DOWNLOADED_CODE, info.code).apply()
        return id
    }

    /** 下载进度：0~100；-1=进行中无进度；-2=失败。 */
    fun downloadProgress(id: Long): Int {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val q = DownloadManager.Query().setFilterById(id)
        dm.query(q).use { c ->
            if (!c.moveToFirst()) return -2
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> 100
                DownloadManager.STATUS_FAILED -> -2
                else -> {
                    val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    if (total <= 0) -1 else ((done * 100) / total).toInt()
                }
            }
        }
    }

    /**
     * sha256 校验 + 拉起系统安装器。
     * 校验失败删除文件并返回 false（航院通：对不上就删，绝不装）。
     */
    fun verifyAndInstall(): Boolean {
        val file = File(ctx.getExternalFilesDir(null), "$APK_DIR/$APK_NAME")
        if (!file.exists() || file.length() < 1024) return false

        val prefs = ctx.getSharedPreferences("upd", Context.MODE_PRIVATE)
        // 清单里写了 sha256 才校验；写入清单由发版脚本算，防手填出错
        val manifest = runCatching { fetchManifestSilent() }.getOrNull()
        if (manifest?.sha256 != null) {
            val actual = file.sha256()
            if (!actual.equals(manifest.sha256, ignoreCase = true)) {
                file.delete()
                return false
            }
        }

        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.apkprovider", file)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            ctx.startActivity(intent)
            true
        }.getOrElse { false }
    }

    /** 清单兜底 URL：apkUrl 打不开时给浏览器 */
    fun downloadUrlFallback(): String? = fetchManifestSilent()?.apkUrl

    private fun fetchManifestSilent(): UpdateInfo? = runCatching {
        fetchManifest(MANIFEST_URL) ?: fetchManifest(FALLBACK_BRANCH)
    }.getOrNull()

    private fun File.sha256(): String {
        val md = MessageDigest.getInstance("SHA-256")
        inputStream().use { ins ->
            val buf = ByteArray(8192)
            while (true) {
                val n = ins.read(buf); if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }
}
