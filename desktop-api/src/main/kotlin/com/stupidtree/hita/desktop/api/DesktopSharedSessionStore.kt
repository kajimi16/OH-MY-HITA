package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey

/** 跨插件共享会话作用域常量。 */
object DesktopSharedSessionScopes {
    /** 深圳校区教务（jw.hitsz.edu.cn / jw-hitsz-edu-cn.hitsz.edu.cn）会话，由教务与成绩插件互通。 */
    const val HITSZ_EAS = "hitsz.eas"
}

/**
 * 跨插件共享会话快照（仅保留在宿主内存中，不写共享明文盘）。
 *
 * `toString()` 屏蔽原始 Cookie 值，仅展示键名以防日志泄露。
 */
class DesktopSharedSession(
    val scope: String,
    val baseUrl: String,
    cookies: Map<String, String>,
    val sourcePluginId: String,
    val updatedAtMillis: Long = System.currentTimeMillis(),
    val accessToken: String? = null,
) {
    val cookies: Map<String, String> = LinkedHashMap(cookies)

    override fun toString(): String =
        "DesktopSharedSession(scope=$scope, baseUrl=$baseUrl, cookieKeys=${cookies.keys.sorted()}, hasAccessToken=${!accessToken.isNullOrBlank()}, source=$sourcePluginId)"
}

/**
 * 宿主提供的跨插件内存会话总线（通过 [KEY] 获取）。
 *
 * 例如用户在「深圳教务」一键登录后，「成绩与 GPA」插件可自动复用同一教务会话并同步，无需二次登录。
 */
interface DesktopSharedSessionStore {
    fun get(scope: String): DesktopSharedSession?

    fun publish(session: DesktopSharedSession)

    fun clear(scope: String)

    fun addListener(scope: String, listener: (DesktopSharedSession?) -> Unit): () -> Unit

    companion object {
        val KEY: ServiceKey<DesktopSharedSessionStore> =
            ServiceKey("hita.desktop.session.shared")
    }
}
