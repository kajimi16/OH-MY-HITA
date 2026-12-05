package com.stupidtree.hitax.uiplugin

import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import com.stupidtree.hitax.market.PresetStateStore
import com.stupidtree.hitax.ui.main.MainActivity
import android.os.Bundle
import android.util.Log
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.drawable.DrawableCompat
import com.google.android.material.color.MaterialColors
import com.stupidtree.hita.api.ComposeUiPlugin
import com.stupidtree.hita.api.PluginUiHost
import com.stupidtree.hita.api.ServiceKey
import com.stupidtree.hitax.HApplication

/**
 * 运行时界面插件的宿主容器。
 *
 * 只做三件事：加载插件、把插件返回的 View 设为内容、转发生命周期。
 * 插件自身没有 Activity/资源表，所以不会出现在系统的组件列表里。
 */
class PluginUiActivity : AppCompatActivity() {

    private var plugin: ComposeUiPlugin? = null
    private var liveSettingsToolbar: Toolbar? = null

    override fun onResume() {
        super.onResume()
        liveSettingsToolbar?.subtitle = com.stupidtree.hitax.livecourse.LiveCourseSettings.pluginSummary(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(EXTRA_PLUGIN_ID) ?: run {
            finish(); return
        }
        val record = UiPluginStore.find(this, id) ?: run {
            Toast.makeText(this, "插件未安装", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        if (UiPluginStore.isDisabled(this, id)) {
            Toast.makeText(this, "插件已停用", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        val compatibility = UiPluginManager(this).compatibility(record)
        if (!compatibility.satisfied) {
            Toast.makeText(
                this,
                "插件依赖未满足：${compatibility.reasons.joinToString("；")}",
                Toast.LENGTH_LONG,
            ).show()
            finish(); return
        }
        try {
            val instance = UiPluginManager(this).instantiate(record)
            plugin = instance
            com.stupidtree.hitax.analytics.UsageAnalytics.record(
                this,
                com.stupidtree.hitax.analytics.UsageEventAllowlist.PLUGIN_OPEN,
                pluginId = id,
            )
            val pageId = sequenceOf("pageId", "section", "target")
                .mapNotNull(args::getString).firstOrNull { it.isNotBlank() }
            val tabIds = record.mainTabs.orEmpty().map { it.id }.toSet()
            val preset = PresetStateStore.tabs(this).let { tabs ->
                tabs.firstOrNull { it.id == pageId && it.id in tabIds }?.container
                    ?: tabs.firstOrNull { it.id == record.id || it.id in tabIds }?.container
            }
            val chrome = resolveUiContainer(
                args.getString("title"), record.name.ifBlank { instance.displayName },
                pageId?.let { record.containerPages?.get(it) }, preset, record.container,
            )
            val content = instance.createView(this, host)
            if (chrome.back != ContainerBack.DEFAULT) {
                onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
                    override fun handleOnBackPressed() = closeFromNavigation(chrome.back)
                })
            }
            val toolbar = Toolbar(this).apply {
                title = chrome.title
                setTitleTextColor(
                    MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.DKGRAY)
                )
                setBackgroundColor(
                    MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.WHITE)
                )
                setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
                navigationIcon?.let {
                    DrawableCompat.setTint(
                        it,
                        MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.DKGRAY),
                    )
                }
                setNavigationContentDescription("返回")
                setNavigationOnClickListener { closeFromNavigation(chrome.back) }
                if (id == com.stupidtree.hitax.livecourse.LIVE_UI_PLUGIN_ID) {
                    liveSettingsToolbar = this
                    subtitle = com.stupidtree.hitax.livecourse.LiveCourseSettings.pluginSummary(this@PluginUiActivity)
                    menu.add("实况设置").apply {
                        setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM)
                        setOnMenuItemClickListener {
                            com.stupidtree.hitax.livecourse.LiveCourseSettingsActivity.open(this@PluginUiActivity)
                            true
                        }
                    }
                }
                elevation = resources.displayMetrics.density * 1f
            }
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    toolbar,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (56 * resources.displayMetrics.density).toInt(),
                    ),
                )
                addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            setContentView(root)
            animateEntry(root, chrome.transition)
        } catch (t: Throwable) {
            Log.e(TAG, "load ui plugin failed: $id", t)
            // 坏插件不应反复拖垮入口：停用后下次直接回退内置页面。
            UiPluginStore.setEnabled(this, id, false)
            Toast.makeText(this, "插件加载失败，已停用：${t.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun closeFromNavigation(back: ContainerBack) {
        when (back) {
            ContainerBack.DEFAULT -> finish()
            ContainerBack.CONFIRM -> {
                if (isFinishing || isDestroyed) return
                if (exitDialog?.isShowing == true) return
                exitDialog = AlertDialog.Builder(this)
                    .setTitle("离开插件页面？")
                    .setNegativeButton("继续使用", null)
                    .setPositiveButton("离开") { _, _ -> finish() }
                    .show()
            }
            ContainerBack.HOME -> {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            }
        }
    }

    private var exitDialog: AlertDialog? = null

    private fun animateEntry(root: View, transition: ContainerTransition) {
        if (transition == ContainerTransition.DEFAULT || transition == ContainerTransition.NONE) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()) return
        root.alpha = 0f
        if (transition == ContainerTransition.SLIDE) root.translationX = resources.displayMetrics.density * 24f
        root.animate().alpha(1f).translationX(0f).setDuration(180).start()
    }

    private val args: android.os.Bundle by lazy {
        android.os.Bundle().apply {
            intent?.getBundleExtra(EXTRA_ARGUMENTS)?.let { putAll(it) }
        }
    }

    private val host = object : PluginUiHost {
        override fun <T : Any> service(key: ServiceKey<T>): T? =
            (application as HApplication).pluginHost.service(key)

        override val arguments: android.os.Bundle get() = args

        override fun close() {
            finish()
        }
    }

    override fun onDestroy() {
        exitDialog?.dismiss()
        runCatching { plugin?.onDestroy() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PLUGIN_ID = "pluginId"
        /** 调用方传参统一放在这个 Bundle 里，避免与宿主内部 extra 冲突。 */
        const val EXTRA_ARGUMENTS = "pluginArguments"
        private const val TAG = "PluginUiActivity"
    }
}
