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
        val density = resources.displayMetrics.density
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((24*density).toInt(), (24*density).toInt(), (24*density).toInt(), 0) }
        val scroll = ScrollView(this).apply { addView(layout) }
        setContentView(scroll)
        layout.addView(TextView(this).apply { text = "桌面信息卡"; textSize = 24f })
        layout.addView(TextView(this).apply { text = "为这张卡片选择内容。余额展示应用最近一次查询结果，水电跟随当前选择的寝室。"; textSize = 15f })
        val initial = savedInstanceState?.getString("options")?.let { InfoCardOptions.decode(it) }
            ?: InfoCardStore.options(this, id)
        val checks = listOf("下节课", "易校园水电", "趣智钱包").mapIndexed { index, title ->
            CheckBox(this).apply { text = title; isChecked = InfoCardStore.kinds[index] in initial.contents; layout.addView(this) }
        }
        val hidden = CheckBox(this).apply { text = "隐私模式：隐藏课程、地点和余额"; isChecked = initial.hidden; layout.addView(this) }
        val background = CheckBox(this).apply { text = "允许后台刷新余额（约每小时，受省电影响）"; isChecked = initial.background; layout.addView(this) }
        val horizontal = CheckBox(this).apply { text = "宽卡片并排显示（窄卡片自动纵向）"; isChecked = initial.horizontal; layout.addView(this) }
        layout.addView(TextView(this).apply { text = "配色" })
        val themes = listOf("light", "dark", "blue")
        val theme = Spinner(this).apply {
            adapter = ArrayAdapter(this@InfoCardConfigActivity, android.R.layout.simple_spinner_dropdown_item, listOf("浅色", "深色", "蓝色"))
            setSelection(themes.indexOf(initial.theme).coerceAtLeast(0)); layout.addView(this)
        }
        readOptions = { InfoCardOptions(checks.mapIndexedNotNull { i, c -> InfoCardStore.kinds[i].takeIf { c.isChecked } },
            hidden.isChecked, background.isChecked, themes[theme.selectedItemPosition], horizontal.isChecked) }
        layout.addView(Button(this).apply {
            text = "保存到桌面"
            setOnClickListener {
                val options = readOptions!!.invoke()
                if (options.contents.isEmpty()) { Toast.makeText(this@InfoCardConfigActivity, "至少选择一项内容", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                InfoCardStore.saveOptions(this@InfoCardConfigActivity, id, options)
                InfoCardRefreshWorker.schedule(this@InfoCardConfigActivity)
                InfoCardWidget.update(this@InfoCardConfigActivity, id)
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        layout.addView(Button(this).apply { text = "取消"; setOnClickListener { finish() } })

    }
    private var readOptions: (() -> InfoCardOptions)? = null
    override fun onSaveInstanceState(outState: Bundle) {
        readOptions?.let { outState.putString("options", it().encode()) }
        super.onSaveInstanceState(outState)
    }
}
