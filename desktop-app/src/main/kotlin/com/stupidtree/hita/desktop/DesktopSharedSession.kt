package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopSharedSession
import com.stupidtree.hita.desktop.api.DesktopSharedSessionStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 宿主进程内跨插件会话总线实现。
 *
 * 仅在内存中保存最近登录过的受信任会话，供同作用域插件免重复登录复用。
 */
internal class HostDesktopSharedSessionStore : DesktopSharedSessionStore {
    private val sessions = ConcurrentHashMap<String, DesktopSharedSession>()
    private val listeners = ConcurrentHashMap<String, CopyOnWriteArrayList<(DesktopSharedSession?) -> Unit>>()

    override fun get(scope: String): DesktopSharedSession? = sessions[scope]

    override fun publish(session: DesktopSharedSession) {
        val copy = DesktopSharedSession(
            scope = session.scope,
            baseUrl = session.baseUrl,
            cookies = session.cookies,
            sourcePluginId = session.sourcePluginId,
            updatedAtMillis = session.updatedAtMillis,
            accessToken = session.accessToken,
        )
        sessions[session.scope] = copy
        notify(session.scope, copy)
    }

    override fun clear(scope: String) {
        if (sessions.remove(scope) != null) {
            notify(scope, null)
        }
    }

    override fun addListener(scope: String, listener: (DesktopSharedSession?) -> Unit): () -> Unit {
        val list = listeners.computeIfAbsent(scope) { CopyOnWriteArrayList() }
        list += listener
        return {
            list -= listener
        }
    }

    private fun notify(scope: String, session: DesktopSharedSession?) {
        val list = listeners[scope] ?: return
        for (listener in list) {
            runCatching { listener(session) }
        }
    }
}
