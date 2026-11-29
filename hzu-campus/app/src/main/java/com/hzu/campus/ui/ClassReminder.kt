package com.hzu.campus.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hzu.campus.R
import com.hzu.campus.data.CredStore
import com.hzu.campus.data.NextClass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 上课提醒：下一节课开始前 10 分钟发通知。
 *
 * 由 ClassAlarmWorker 每分钟被 WorkManager 唤醒检查（近实时、低功耗）。
 * 发过的课用日期+课程标记去重，绝不重复打扰。
 */
object ClassReminder {

    const val CHANNEL_ID = "class_reminder"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(
            CHANNEL_ID, "上课提醒", NotificationManager.IMPORTANCE_HIGH
        )
        ch.description = "每节课开始前 10 分钟提醒"
        nm.createNotificationChannel(ch)
    }

    fun hasPermission(ctx: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }

    /** 检查并发通知。返回是否发了。 */
    fun checkAndNotify(ctx: Context): Boolean {
        ensureChannel(ctx)
        if (!hasPermission(ctx)) return false

        val next = NextClass.find(
            CredStore.timetableCache, CredStore.termStart
        ) ?: return false

        // 提前分钟数由用户在「消息设置」里配置（默认 10）
        val lead = CredStore.reminderLeadMin
        // 只在 [1, lead] 分钟窗口内触发
        if (next.minutesUntil !in 1..lead) return false

        // 去重键：日期+课程+节次
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
        val key = "notified_" + day + "_" + next.period + "_" + next.courseName
        if (CredStore.raw.getBoolean(key, false)) return false

        val hhmm = String.format(
            Locale.CHINA, "%02d:%02d",
            next.startMinOfDay / 60, next.startMinOfDay % 60
        )
        val when2 = if (next.minutesUntil == 0) "正在上课" else (next.minutesUntil.toString() + " 分钟后上课（提醒设置 " + lead + " 分钟）")
        val big = "第 " + next.period + " 节 " + hhmm + "\n" +
                (next.classroom.ifBlank { "教室待定" })

        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(when2 + "：" + next.courseName)
            .setContentText(big.replace("\n", " · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        runCatching {
            NotificationManagerCompat.from(ctx).notify(next.period, n)
            CredStore.raw.edit().putBoolean(key, true).apply()
        }
        return true
    }
}
