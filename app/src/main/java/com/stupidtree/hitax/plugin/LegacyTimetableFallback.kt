package com.stupidtree.hitax.plugin

import android.app.Application
import android.content.Context
import android.util.Log
import com.stupidtree.hita.kernel.PluginHost
import com.stupidtree.hitax.BuildConfig
import com.stupidtree.hitax.market.PluginInstaller
import com.stupidtree.hitax.market.PresetStateStore

/** Legacy app-shell and cold widget entry share the same local timetable activation. */
internal object LegacyTimetableFallback {
    fun supports(context: Context): Boolean =
        when (PresetStateStore.activeId(context)) {
            "hita-l-1.5.3", "hita-cute-1.6.0" -> true
            else -> false
        }

    @Synchronized
    fun ensure(application: Application, host: PluginHost) {
        if (BuildConfig.HITA_SLIM_HOST || !supports(application)) return
        val pluginId = "com.stupidtree.hitax.timetable"
        if (host.tabs.find("hita.timeline") != null) return
        Log.i("LegacyTimetable", "legacy timetable tabs missing; loading builtin HitaPlugin")
        // 先实例化再卸载：反射/构造失败时保留正在运行的 core 服务。
        val plugin = runCatching {
            val clazz = Class.forName(
                "com.stupidtree.hitax.plugin.HitaPlugin",
                true,
                application.javaClass.classLoader,
            )
            clazz.getConstructor(Application::class.java)
                .newInstance(application) as com.stupidtree.hita.api.Plugin
        }.onFailure {
            Log.e("LegacyTimetable", "legacy timetable fallback load failed", it)
        }.getOrElse { return }
        host.uninstall(pluginId)
        runCatching { host.install(plugin) }
            .onFailure { Log.e("LegacyTimetable", "legacy timetable fallback install failed", it) }
        if (host.tabs.find("hita.timeline") != null) return
        // 激活失败时恢复 headless core，至少保留 TimetableService。
        runCatching {
            PluginInstaller(application, host)
                .setEnabled(pluginId, true)
        }.onFailure { Log.e("LegacyTimetable", "legacy timetable rollback failed", it) }
    }
}
