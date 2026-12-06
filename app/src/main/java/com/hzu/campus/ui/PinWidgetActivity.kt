package com.hzu.campus.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import android.os.Bundle
import android.widget.Toast

class PinWidgetActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = AppWidgetManager.getInstance(this)
        if (Build.VERSION.SDK_INT < 26 || !manager.isRequestPinAppWidgetSupported) {
            Toast.makeText(this, "请长按桌面空白处 → 小部件 → 湖院通信息卡", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val providers = listOf(InfoCardWidget::class.java, TodayWidget::class.java, NextClassWidget::class.java)
        val ui = CampusControls(this)
        val root = ui.root("添加桌面卡片", "选择卡片类型，随后在桌面启动器中确认添加。")
        listOf("组合信息卡", "今日课表", "下节课").forEachIndexed { index, title ->
            val card = ui.card(root)
            ui.label(card, title, 22f, true)
            ui.label(card, listOf("自由组合课程、水电和钱包，添加后可设置内容和配色。", "展示已同步的今日课程与地点。", "快速查看接下来的课程安排。")[index], 14f)
            ui.action(card, "添加$title") {
                val accepted = manager.requestPinAppWidget(ComponentName(this, providers[index]), null, null)
                Toast.makeText(this, if (accepted) "请确认添加，添加后可点击卡片上的设置选择内容"
                    else "请长按桌面空白处手动添加小部件", Toast.LENGTH_LONG).show()
                finish()
            }
        }
        ui.action(root, "取消", primary = false) { finish() }
    }
}
