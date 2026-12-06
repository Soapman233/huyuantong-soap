package com.hzu.campus.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.*
import com.hzu.campus.data.InfoCardStore
import com.hzu.campus.data.InfoCardOptions

/** Each widget instance owns its selection; Cancel leaves its previous selection intact. */
class InfoCardConfigActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val manager = AppWidgetManager.getInstance(this)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID ||
            manager.getAppWidgetInfo(id)?.provider != ComponentName(this, InfoCardWidget::class.java)) { finish(); return }
        val ui = CampusControls(this)
        val layout = ui.root("桌面信息卡", "为这张卡片选择内容。余额展示最近一次查询结果，水电跟随当前选择的寝室。")
        val initial = savedInstanceState?.getString("options")?.let { InfoCardOptions.decode(it) }
            ?: InfoCardStore.options(this, id)
        val contents = ui.card(layout)
        ui.label(contents, "显示内容", bold = true)
        val checks = listOf("下节课", "易校园水电", "趣智钱包").mapIndexed { index, title ->
            ui.check(contents, title, InfoCardStore.kinds[index] in initial.contents)
        }
        val preferences = ui.card(layout)
        ui.label(preferences, "隐私与更新", bold = true)
        val hidden = ui.check(preferences, "隐藏课程、地点和余额", initial.hidden)
        val background = ui.check(preferences, "允许后台刷新余额（约每小时，受省电影响）", initial.background)
        val horizontal = ui.check(preferences, "宽卡片并排显示（窄卡片自动纵向）", initial.horizontal)
        val appearance = ui.card(layout)
        ui.label(appearance, "卡片配色", bold = true)
        val themes = listOf("light", "dark", "blue")
        val theme = Spinner(this).apply {
            adapter = object : ArrayAdapter<String>(this@InfoCardConfigActivity, android.R.layout.simple_spinner_dropdown_item, listOf("浅色", "深色", "蓝色")) {
                override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View =
                    super.getView(position, convertView, parent).also { view ->
                        (view as? TextView)?.setTextColor(if (AppAppearance.dark(this@InfoCardConfigActivity)) android.graphics.Color.WHITE else android.graphics.Color.BLACK)
                    }
            }
            contentDescription = "卡片配色"
            minimumHeight = ui.dp(48)
            setSelection(themes.indexOf(initial.theme).coerceAtLeast(0)); appearance.addView(this)
        }
        readOptions = { InfoCardOptions(checks.mapIndexedNotNull { i, c -> InfoCardStore.kinds[i].takeIf { c.isChecked } },
            hidden.isChecked, background.isChecked, themes[theme.selectedItemPosition], horizontal.isChecked) }
        ui.action(layout, "保存到桌面") {
            val options = readOptions!!.invoke()
            if (options.contents.isEmpty()) { Toast.makeText(this@InfoCardConfigActivity, "至少选择一项内容", Toast.LENGTH_SHORT).show(); return@action }
            InfoCardStore.saveOptions(this@InfoCardConfigActivity, id, options)
            InfoCardRefreshWorker.schedule(this@InfoCardConfigActivity)
            InfoCardWidget.update(this@InfoCardConfigActivity, id)
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
        ui.action(layout, "取消", primary = false) { finish() }

    }
    private var readOptions: (() -> InfoCardOptions)? = null
    override fun onSaveInstanceState(outState: Bundle) {
        readOptions?.let { outState.putString("options", it().encode()) }
        super.onSaveInstanceState(outState)
    }
}
