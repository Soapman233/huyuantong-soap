package com.hzu.campus.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.app.Activity
import android.widget.Toast

/**
 * 透明 Activity：立即 requestPinAppWidget 弹出系统"添加小组件"对话框。
 * Android 8+ 官方 API（lingion/sleepy 开源项目同款方案），MIUI/鸿蒙等
 * 国产桌面在支持 isRequestPinAppWidgetSupported 时均可用，无需用户手动长按。
 */
class PinWidgetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 系统对话框点"添加"后的成功回调
        if (intent?.action == "com.hzu.campus.PIN_SUCCESS") {
            Toast.makeText(this, "小组件已添加到桌面", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        window.attributes.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        window.setBackgroundDrawableResource(android.R.color.transparent)
        window.setDimAmount(0f)

        val awm = AppWidgetManager.getInstance(this)
        if (!awm.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "系统不支持一键添加：请长按桌面空白处 → 小部件 → 湖院通", Toast.LENGTH_LONG).show()
            window.decorView.postDelayed({ finish() }, 3000)
            return
        }
        // 选尺寸：课表组件（4x2）或下节课组件（2x2）
        val options = arrayOf("课表组件（4x2 · 今天/明天课程）", "下节课组件（2x2 · 下一节大字）")
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("选择要添加的组件")
            .setItems(options) { _, which ->
                val cn = ComponentName(this,
                    if (which == 0) TodayWidget::class.java else NextClassWidget::class.java)
                val successIntent = Intent(this, PinWidgetActivity::class.java).apply {
                    action = "com.hzu.campus.PIN_SUCCESS"
                }
                val successPi = android.app.PendingIntent.getActivity(
                    this, 1, successIntent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                if (!awm.requestPinAppWidget(cn, null, successPi)) {
                    Toast.makeText(this, "当前桌面拒绝了一键添加，请长按桌面手动添加", Toast.LENGTH_LONG).show()
                }
            }
            .setOnCancelListener { finish() }
            .show()
    }
}
