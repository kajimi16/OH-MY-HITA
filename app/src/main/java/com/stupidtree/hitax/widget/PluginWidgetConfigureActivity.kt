package com.stupidtree.hitax.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.stupidtree.hita.api.WidgetContentProvider
import com.stupidtree.hitax.uiplugin.UiPluginManager
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** 选择数据源与此实例的外观，不修改其他小组件。 */
class PluginWidgetConfigureActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private data class Source(val id: String, val title: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val manager = AppWidgetManager.getInstance(this)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (!PluginWidgetProvider.ownsWidget(this, manager, id)) {
            finish()
            return
        }
        val current = PluginWidgetProvider.settings(this, id)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).roundToInt()
            setPadding(padding, padding, padding, padding)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        root.addView(TextView(this).apply { text = "课表小组件"; textSize = 22f })
        fun dropdown(label: String, labels: List<String>): Spinner {
            root.addView(TextView(this).apply { text = label })
            return Spinner(this, Spinner.MODE_DROPDOWN).also {
                it.contentDescription = label
                it.adapter = options(labels)
                root.addView(it)
            }
        }
        var sources = listOf(Source(WidgetSettings.TODAY, "宿主今日课表与倒计时"))
        val sourceView = dropdown("数据源", sources.map { it.title })
        val themes = WidgetTheme.entries
        val themeView = dropdown("背景样式", listOf("跟随系统", "浅色", "深色", "半透明深色"))
        themeView.setSelection(themes.indexOf(current.theme))
        val opacities = WidgetSettings.opacities
        val opacityView = dropdown("背景不透明度", opacities.map { "$it%" })
        opacityView.setSelection(opacities.indexOf(if (current.source == null) 100 else current.opacity))
        root.addView(Button(this).apply {
            text = "保存"
            setOnClickListener {
                if (!PluginWidgetProvider.ownsWidget(this@PluginWidgetConfigureActivity, manager, id)) {
                    finish()
                    return@setOnClickListener
                }
                PluginWidgetProvider.configure(
                    this@PluginWidgetConfigureActivity, id, WidgetSettings(
                        sources[sourceView.selectedItemPosition].id,
                        themes[themeView.selectedItemPosition],
                        opacities[opacityView.selectedItemPosition],
                    ),
                )
                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                finish()
            }
        })
        root.addView(Button(this).apply {
            text = "取消"
            setOnClickListener { finish() }
        })
        // 编辑旧实例时在插件加载前仍显示它的已选 ID，避免快速保存误换数据源。
        val oldSource = current.source?.takeUnless { it == WidgetSettings.TODAY }
        if (oldSource != null) {
            sources = sources + Source(oldSource, "当前插件（加载中）")
            sourceView.adapter = options(sources.map { it.title })
            sourceView.setSelection(1)
        }
        executor.execute {
            val plugins = UiPluginManager(applicationContext)
            val installed = runCatching {
                plugins.installed().filter { it.enabled }.mapNotNull { record ->
                    if (runCatching { plugins.instantiate(record) is WidgetContentProvider }.getOrDefault(false)) {
                        Source(record.id, record.name)
                    } else null
                }
            }.getOrDefault(emptyList())
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val selected = sources.getOrNull(sourceView.selectedItemPosition)?.id
                val base = listOf(Source(WidgetSettings.TODAY, "宿主今日课表与倒计时")) + installed
                sources = if (oldSource != null && base.none { it.id == oldSource }) {
                    base + Source(oldSource, "当前插件（不可用）")
                } else base
                sourceView.adapter = options(sources.map { it.title })
                sourceView.setSelection(sources.indexOfFirst { it.id == selected }.coerceAtLeast(0))
            }
        }
    }

    private fun options(labels: List<String>) =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
