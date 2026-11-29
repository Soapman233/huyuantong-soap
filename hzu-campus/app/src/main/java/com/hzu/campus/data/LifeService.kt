package com.hzu.campus.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * 生活服务的「入口聚合」。
 *
 * 设计立场（重要）：
 *   这三家（U净 / 趣智 / 易校园）都没有对第三方开放的 API，
 *   而且都要求官方容器完成支付/设备控制。
 *   所以这里只做**扫码识别 + 拉官方**，不做逆向、不代扣费、不读对方数据。
 *   好处是永远不会因为对方改接口而失效，也没有挤号风险。
 */
object LifeService {

    data class Target(
        val name: String,
        val emoji: String,
        val hint: String
    )

    /** 按扫码得到的 URL / 文本判断属于哪家 */
    fun classify(raw: String): Target? {
        val s = raw.lowercase()
        return when {
            s.contains("littleswan") || s.contains("ujing") || s.contains("u_download") ->
                Target("U净饮水", "💧", "将打开 U净 / 支付宝小程序")

            s.contains("china-qzxy") || s.contains("qzxy") || s.contains("klcxkj") ->
                Target("趣智校园", "🚿", "将打开 趣智校园 App / 支付宝小程序")

            s.contains("xiaofubao") || s.contains("yunma") || s.contains("yxy") ->
                Target("易校园", "⚡", "将打开 易校园")

            else -> null
        }
    }

    /**
     * 尝试用系统方式打开。
     * 优先支付宝小程序（对第三方跳转最宽松），其次浏览器，最后应用商店。
     */
    fun open(ctx: Context, rawUrl: String) {
        // 1. 先试原始链接（小程序码本身就是 http 链接，支付宝/微信通常会接管）
        if (tryView(ctx, Uri.parse(rawUrl))) return

        // 2. 兜底：用浏览器打开
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            return
        } catch (_: Exception) { }

        toast(ctx, "没有能打开这个链接的应用")
    }

    private fun tryView(ctx: Context, uri: Uri): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        true
    } catch (_: Exception) {
        false
    }

    /** 直接拉起某个官方 App（包名已知时） */
    fun launchApp(ctx: Context, pkg: String): Boolean =
        ctx.packageManager.getLaunchIntentForPackage(pkg)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(it)
            true
        } ?: false

    fun isInstalled(ctx: Context, pkg: String): Boolean = try {
        ctx.packageManager.getPackageInfo(pkg, 0); true
    } catch (_: Exception) { false }

    /**
     * 直接用任意 scheme/URL 拉起外部（alipays://、https:// 都行）。
     * 返回是否有 Activity 接住。
     */
    fun openRaw(ctx: Context, uriText: String): Boolean = try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriText)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        true
    } catch (_: Exception) {
        false
    }

    private fun toast(ctx: Context, m: String) =
        Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()

    // 已知包名（Android 11+ 需在 manifest 的 <queries> 里声明才能查）
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"
    const val PKG_WECHAT = "com.tencent.mm"
    const val PKG_UJING = "com.midea.vm.washer"
    const val PKG_QUZHI = "com.klcxkj.zqxy"
    const val PKG_YIXIAOYUAN = "cn.com.yunma.school.app"
    const val PKG_CHAOXING = "com.chaoxing.mobile"
    const val PKG_ATRUST = "com.sangfor.atrust"
}
