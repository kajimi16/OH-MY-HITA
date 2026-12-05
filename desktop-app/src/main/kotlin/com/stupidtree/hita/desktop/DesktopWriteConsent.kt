package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.api.DesktopWriteConsentService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 宿主全局写操作风险协议服务实现。
 *
 * 协议确认版本号持久化在 [com.stupidtree.hita.desktop.data.DesktopConfig.writeActionsConsentVersion]，
 * 并在状态变更时同步通知 UI 与已注册监听器。
 */
internal class HostDesktopWriteConsentService(
    initialAcceptedVersion: Int = 0,
    private val onVersionChanged: (Int) -> Unit = {},
    override val currentVersion: Int = DesktopWriteConsentService.DEFAULT_CONSENT_VERSION,
) : DesktopWriteConsentService {

    private val acceptedVersion = AtomicInteger(initialAcceptedVersion.coerceAtLeast(0))
    private val listeners = CopyOnWriteArrayList<(Boolean) -> Unit>()

    override fun isAccepted(): Boolean = acceptedVersion.get() >= currentVersion

    override fun consentSummary(): String = DesktopWriteConsentService.RISK_DISCLAIMER_ZH

    override fun accept() {
        val prev = acceptedVersion.getAndSet(currentVersion)
        onVersionChanged(currentVersion)
        if (prev < currentVersion) {
            notifyListeners(true)
        }
    }

    override fun revoke() {
        val prev = acceptedVersion.getAndSet(0)
        onVersionChanged(0)
        if (prev >= currentVersion) {
            notifyListeners(false)
        }
    }

    override fun addListener(listener: (Boolean) -> Unit): () -> Unit {
        listeners += listener
        return {
            listeners -= listener
        }
    }

    private fun notifyListeners(accepted: Boolean) {
        for (listener in listeners) {
            runCatching { listener(accepted) }
        }
    }
}
