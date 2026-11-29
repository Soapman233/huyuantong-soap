package com.hzu.campus.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.hzu.campus.R

/**
 * 「在桌面创建课表部件」按钮的桥接实现。
 *
 * 兼容性说明（实测反馈）：
 *   - 原生/Pixel launcher：requestPinAppWidget 正常弹窗 ✅
 *   - 小米 MIUI：requestPinAppWidget 大多静默失败 ❌（系统限制）
 *     → 检测到 MIUI 直接走引导 Toast，给出精确路径
 *   - 华为/OPPO 等其他 ROM：多数支持 pin 请求
 */
object WidgetInstaller {

    fun requestPin(ctx: Context): String {
        // MIUI 直接引导（requestPinAppWidget 在小米上基本无效）
        val isMiui = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
                Build.BRAND.equals("Xiaomi", ignoreCase = true) ||
                Build.BRAND.equals("Redmi", ignoreCase = true) ||
                !Build.BRAND.isNullOrBlank() && Build.BRAND.contains("mi", ignoreCase = true) &&
                Build.MANUFACTURER.contains("Xiaomi", ignoreCase = true)

        if (isMiui) return "miui"

        val mgr = ctx.getSystemService(Context.APPWIDGET_SERVICE) as? AppWidgetManager
            ?: return "unsupported"
        if (!mgr.isRequestPinAppWidgetSupported) return "unsupported"

        return try {
            val provider = ComponentName(ctx, TodayWidget::class.java)
            mgr.requestPinAppWidget(provider, Bundle.EMPTY, null)
            "requested"
        } catch (e: Exception) {
            "error"
        }
    }

    fun toastResult(ctx: Context, result: String) {
        when (result) {
            "requested" -> Toast.makeText(ctx,
                "请在系统弹窗里点「添加」确认", Toast.LENGTH_LONG).show()
            "miui" -> Toast.makeText(ctx,
                "小米桌面不支持一键创建。方法：长按桌面空白处 → 添加小部件 → 找到「湖院通」→ 拖到桌面",
                Toast.LENGTH_LONG).show()
            "unsupported" -> Toast.makeText(ctx,
                "这个桌面不支持一键创建。方法：长按桌面 → 小部件 → 湖院通",
                Toast.LENGTH_LONG).show()
            else -> Toast.makeText(ctx,
                "创建失败，请长按桌面手动添加小部件", Toast.LENGTH_LONG).show()
        }
    }
}
