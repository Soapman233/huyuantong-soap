package com.hzu.campus.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.hzu.campus.data.CredStore

/**
 * 网页登录的启动与激活衔接。
 *
 * 🔴 时序（这是之前反复失败的根因）：
 *   1. 点「网页登录」→ 打开 ZfWebLoginActivity
 *   2. 用户在 CAS 登录 → 落到教务首页
 *   3. onPageFinished 自动 capture() → Cookie 存进 CredStore → setResult(RESULT_OK) → finish
 *   4. ⬅ 这里（且只有这里）才能调 webloginActivate 激活——Cookie 已落盘
 *   5. webloginActivate：cookie 灌进原生客户端 → 拉课表验证 → 绑定完成
 *
 * 之前把第 5 步放在第 1 步后面立刻执行，Cookie 还是空的，必然失败。
 */
object WebLoginLauncher {

    private const val REQ = 3001

    fun launch(ctx: Context) {
        val activity = ctx as? Activity ?: run {
            ctx.startActivity(
                Intent(ctx, ZfWebLoginActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        activity.startActivityForResult(
            Intent(activity, ZfWebLoginActivity::class.java), REQ
        )
    }

    /** MainActivity 在 onActivityResult 里调用 */
    fun onResult(ctx: Context, requestCode: Int, resultCode: Int) {
        if (requestCode != REQ || resultCode != Activity.RESULT_OK) return
        // Cookie 已由 ZfWebLoginActivity 存入 CredStore，此时激活才是安全的
        Thread {
            try {
                val cookie = CredStore.zfCookie
                if (!cookie.isNullOrBlank()) {
                    // 激活逻辑内联（webloginActivate 需要 Bridge 实例的 web 引用，这里独立实现）：
                    // cookie 灌进 ZfClient 单例 → 拉课表验证 → 回填学号 → 写缓存
                    val zf = com.hzu.campus.net.Bridge.instance
                    zf.setCookie(cookie)
                    val tt = zf.fetchTimetable(
                        java.util.Calendar.getInstance().let { c ->
                            val y = c.get(java.util.Calendar.YEAR)
                            if (c.get(java.util.Calendar.MONTH) + 1 >= 8) y.toString() else (y - 1).toString()
                        },
                        if (java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1 >= 8 ||
                            java.util.Calendar.getInstance().get(java.util.Calendar.MONTH) + 1 <= 1) "3" else "12"
                    )
                    if (CredStore.username.isNullOrBlank() && tt.student.xh.isNotBlank()) {
                        CredStore.username = tt.student.xh
                    }
                    postToast(ctx, "网页登录绑定成功，正在同步…")
                }
            } catch (e: Exception) {
                postToast(ctx, "激活失败：${e.message ?: "未知错误"}")
            }
        }.start()
    }

    private fun postToast(ctx: Context, msg: String) {
        android.os.Handler(ctx.mainLooper).post {
            android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

