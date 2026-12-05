package com.stupidtree.hitax.livecourse

import android.content.Context

internal object LiveCourseSettings {
    private const val PREFS = "live_courses"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_OVERRIDE = "lead_override"
    private const val KEY_REGULAR = "include_regular"
    private const val KEY_DISMISS = "auto_dismiss"

    fun read(context: Context): LiveCourseOptions {
        val data = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        return LiveCourseOptions(
            enabled = data[KEY_ENABLED] as? Boolean ?: true,
            leadOverride = (data[KEY_OVERRIDE] as? Int)?.takeIf { it in 0..60 },
            includeRegular = data[KEY_REGULAR] as? Boolean ?: false,
            autoDismiss = data[KEY_DISMISS] as? Boolean ?: true,
        )
    }

    fun isEnabled(context: Context): Boolean = read(context).enabled

    fun pluginSummary(context: Context): String {
        val options = read(context)
        return when {
            !options.enabled -> "实况通知已关闭"
            options.leadOverride == null -> "提醒沿用插件默认时间"
            options.leadOverride == 0 -> "实况设置：上课时显示"
            else -> "实况设置：提前 " + options.leadOverride + " 分钟"
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) = update(context) { it.copy(enabled = enabled) }

    fun update(context: Context, transform: (LiveCourseOptions) -> LiveCourseOptions) {
        val value = transform(read(context))
        val editor = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, value.enabled)
            .putBoolean(KEY_REGULAR, value.includeRegular)
            .putBoolean(KEY_DISMISS, value.autoDismiss)
        val lead = value.leadOverride
        if (lead == null) editor.remove(KEY_OVERRIDE) else editor.putInt(KEY_OVERRIDE, normalizeLead(lead))
        editor.apply()
        LiveCourseCoordinator.refresh(context, allowGuard = true)
    }
}
