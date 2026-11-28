package com.hzu.campus

import android.app.Application
import com.hzu.campus.data.CredStore
import com.hzu.campus.ui.ClassAlarmWorker
import com.hzu.campus.ui.ClassReminder
import com.hzu.campus.ui.WebCacheJanitor
import kotlin.concurrent.thread

class CampusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        CredStore.init(this)

        // 🔴 全局崩溃兜底：主线程异常不再闪退，弹提示并尝试恢复
        // （小米 WebView 在 CAS 页偶发渲染崩溃，setResult 链路偶发 NPE）
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                android.util.Log.e("CampusCrash", "uncaught on ${t.name}", e)
                runCatching {
                    android.widget.Toast.makeText(
                        this@CampusApp,
                        "出错了但已拦截：${e.message?.take(80) ?: e.javaClass.simpleName}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                // 给 Toast 一点显示时间，然后交回系统（避免死循环只拦截一次）
                Thread.sleep(1200)
            } catch (_: Throwable) { }
            defaultHandler?.uncaughtException(t, e)
        }
        // 启动时后台清一次 WebView 缓存（保留 Cookie），避免越用越大
        thread(start = true, isDaemon = true, name = "cache-janitor") {
            runCatching { WebCacheJanitor.autoClean(this@CampusApp) }
        }
        // 后台同步 Job（航院通 AutoJob 同款）：30 分钟~2小时静默跑一次
        runCatching { com.hzu.campus.ui.SyncJob.schedule(this) }
        // 上课提醒：注册周期检查（15 分钟粒度）+ 打开 App 时立即查一次
        runCatching {
            ClassReminder.ensureChannel(this)
            ClassAlarmWorker.schedule(this)
        }
        thread(start = true, isDaemon = true, name = "class-check") {
            runCatching { ClassReminder.checkAndNotify(this@CampusApp) }
        }
    }

    companion object {
        lateinit var instance: CampusApp
            private set
    }
}
