package com.hzu.campus.ui

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * 上课提醒 Worker：每 15 分钟醒一次检查"下一节课是否进入 10 分钟窗口"。
 *
 * 为什么 15 分钟而不是 1 分钟：
 *   WorkManager 最小周期就是 15 分钟，且系统会合并到 Doze 窗口；
 *   15 分钟粒度配合 [1,10] 分钟窗口，绝大多数情况都能命中；
 *   真正掐点的保障是：用户打开 App 时 Bridge/onCreate 也会触发一次检查。
 */
class ClassAlarmWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        runCatching { ClassReminder.checkAndNotify(applicationContext) }
        // 🔴 用户设置的自动同步间隔：到期的后台静默同步（教务课表/成绩/考试）
        runCatching { com.hzu.campus.net.Bridge.autoSyncNow() }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<ClassAlarmWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "class_alarm", ExistingPeriodicWorkPolicy.KEEP, req
            )
        }
    }
}
