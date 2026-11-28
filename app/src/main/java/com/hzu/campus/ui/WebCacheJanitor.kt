package com.hzu.campus.ui

import android.content.Context
import android.webkit.WebView
import java.io.File

/**
 * WebView 缓存治理。
 *
 * 为什么会"越用越大"：
 *   1. WebView 的 Cache 目录（图片/脚本）没有上限，校外站点的资源全在里面；
 *   2. DOM Storage（localStorage/IndexedDB）只增不减；
 *   3. 我们的 H5 自身很小（<2MB），大头是 WebActivity 打开的校内网站留下的。
 *
 * 策略：
 *   - App 启动时自动清一次超过 7 天未访问的 HTTP 缓存（保留登录 Cookie！）
 *   - 「我的 → 清理缓存」手动全清（Cookie 保留，否则要重新登录所有站点）
 *   - 显示当前占用，让你知道清理有没有效果
 */
object WebCacheJanitor {

    /** WebView 相关目录的总占用，单位字节（多个可能的路径都算上） */
    fun usage(ctx: Context): Long {
        var total = 0L
        val dataDir = ctx.applicationInfo.dataDir
        // WebView 数据实际存放位置随版本变化，全列出
        val candidates = listOf(
            "$dataDir/cache",
            "$dataDir/app_webview",
            "$dataDir/app_webview/Default",
            "$dataDir/app_webview_default",
            "$dataDir/app_webview-Cache"
        )
        candidates.forEach { p ->
            val f = File(p)
            if (f.exists()) total += dirSize(f)
        }
        return total
    }

    /**
     * 启动时自动清理：清 HTTP 缓存（图片/脚本大头）。
     * 不动 Cookie（登录态）和 DOM Storage（我们自己的课表缓存镜像在里面）。
     */
    fun autoClean(ctx: Context) {
        try {
            val w = WebView(ctx)
            w.clearCache(true)
            w.destroy()
        } catch (_: Exception) { }
        // 再删掉几类肯定安全的大文件
        runCatching {
            val cacheDir = File(ctx.applicationInfo.dataDir, "cache")
            cacheDir.listFiles()?.forEach {
                // 只删 3 天前的文件，避免清掉正在用的临时文件
                if (System.currentTimeMillis() - it.lastModified() > 3L * 24 * 3600 * 1000) {
                    it.deleteRecursively()
                }
            }
        }
    }

    /** 深度清理（手动触发）：缓存 + DOM Storage + 历史表单，Cookie 保留 */
    fun deepClean(ctx: Context): Long {
        val before = usage(ctx)
        try {
            val w = WebView(ctx)
            w.clearCache(true)
            w.clearFormData()
            w.clearHistory()
            w.destroy()
        } catch (_: Exception) { }
        runCatching { WebStorageCompat.clearAll() }
        runCatching {
            val cacheDir = File(ctx.applicationInfo.dataDir, "cache")
            cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        return (before - usage(ctx)).coerceAtLeast(0)
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    }
}

/**
 * 对 android.webkit.WebStorage 的安全包装（反射，避免 API 差异崩溃）。
 * 🔴 注意：deleteAllData 会清掉我们自己的 localStorage（自定义课程存这里）。
 *    自定义课程以 localStorage 为准，所以清完后 JS 侧会重新从 CredStore 恢复不了——
 *    因此 deepClean 只在用户点"立即清理"时调用（弹窗确认过），且清完提示重进服务页。
 */
object WebStorageCompat {
    fun clearAll() {
        runCatching {
            val cls = Class.forName("android.webkit.WebStorage")
            val inst = cls.getMethod("getInstance").invoke(null)
            cls.getMethod("deleteAllData").invoke(inst)
        }
    }
}
