package com.hzu.campus.ui

import android.annotation.SuppressLint
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.hzu.campus.data.CredStore

/**
 * 后台同步 Job（航院通 AutoJob 同款架构）：
 *
 * 起一个隐形 WebView 加载 assets/web/index.html?bg=1，
 * JS 侧走完同步流程后调 window.__bgDone(json)，
 * Java 轮询接收 → 解析 → 写 SharedPreferences → 刷 widget。
 *
 * 为什么不直接用 OkHttp 在 Java 里同步：
 *   同步逻辑（登录自愈、接口降级、字段解析）全部在 JS 里已实现且测过，
 *   Java 重复一遍必然出两套 bug。复用 H5 是航院通踩坑后的架构选择。
 */
class SyncJob : JobService() {

    private val ui = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var params: JobParameters? = null
    private var finished = false
    private var polls = 0

    companion object {
        const val JOB_ID = 7210

        /** JS 完成后把结果塞这里（Java 轮询读） */
        @Volatile
        var lastResult: String? = null

        fun schedule(ctx: Context) {
            val jm = ctx.getSystemService(JOB_SCHEDULER_SERVICE) as android.app.job.JobScheduler
            val req = android.app.job.JobInfo.Builder(
                JOB_ID,
                ComponentName(ctx, SyncJob::class.java)
            )
                .setMinimumLatency(30 * 60 * 1000L)      // 30 分钟后首跑
                .setOverrideDeadline(2 * 60 * 60 * 1000L) // 最迟 2 小时
                .setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            try {
                jm.schedule(req)
            } catch (_: Exception) { }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onStartJob(params: JobParameters): Boolean {
        this.params = params
        finished = false
        polls = 0
        lastResult = null

        if (!CredStore.isBound()) {
            jobFinished(params, false)
            return false
        }

        ui.post {
            try {
                startWebView()
            } catch (e: Throwable) {
                jobFinished(params, false)
            }
        }
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun startWebView() {
        val w = WebView(this)
        web = w
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
        }
        CookieManagerCompat.acceptAll()

        w.webViewClient = object : WebViewClient() {
            // 航院通同款：拦截 app.local 域，直接从 assets 喂 H5，
            // 这样 JS 里的相对路径 fetch 都能正常走
            override fun shouldInterceptRequest(
                view: WebView, req: android.webkit.WebResourceRequest
            ): WebResourceResponse? {
                if (req.url.host == "app.local") {
                    var path = req.url.path ?: "/"
                    if (path == "/") path = "/index.html"
                    return try {
                        val mime = when {
                            path.endsWith(".js") -> "application/javascript"
                            path.endsWith(".css") -> "text/css"
                            path.endsWith(".html") -> "text/html"
                            else -> "application/octet-stream"
                        }
                        WebResourceResponse(
                            mime, "utf-8",
                            assets.open("web$path")
                        )
                    } catch (e: Exception) {
                        WebResourceResponse(
                            "text/plain", "utf-8", 404, "Not Found", null,
                            java.io.ByteArrayInputStream("404".toByteArray())
                        )
                    }
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                // 页面就绪：启动后台同步模式
                view.evaluateJavascript(
                    "window.__bgStart && window.__bgStart()", null
                )
                schedulePoll()
            }
        }

        w.loadUrl("https://app.local/index.html?bg=1")
    }

    /** 每 1.2 秒轮询 JS 结果（航院通同款节奏），最多等 90 秒 */
    private fun schedulePoll() {
        ui.postDelayed({
            if (finished) return@postDelayed
            polls++
            try {
                web?.evaluateJavascript(
                    "(window.__bgState && window.__bgState()) || ''"
                ) { result ->
                    val s = result?.trim()?.trim('"') ?: ""
                    if (s.isNotBlank() && s != "null" && s != "running") {
                        lastResult = s
                        finishJob(true)
                    } else if (polls > 75) {
                        finishJob(false)
                    } else {
                        schedulePoll()
                    }
                }
            } catch (e: Throwable) {
                finishJob(false)
            }
        }, 1200)
    }

    private fun finishJob(ok: Boolean) {
        if (finished) return
        finished = true
        try {
            web?.destroy()
        } catch (_: Throwable) { }
        web = null
        params?.let { jobFinished(it, !ok) }
        // 刷 widget（数据已在 JS 侧写入 CredStore，widget 直接读）
        try { TodayWidget.updateAll(this) } catch (_: Throwable) { }
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        finished = true
        try {
            ui.removeCallbacksAndMessages(null)
            web?.destroy()
        } catch (_: Throwable) { }
        web = null
        return false
    }
}

object CookieManagerCompat {
    fun acceptAll() {
        android.webkit.CookieManager.getInstance().setAcceptCookie(true)
    }
}
