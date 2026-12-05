package com.stupidtree.hita.desktop.api

import com.stupidtree.hita.api.ServiceKey

/**
 * 宿主全局写操作风险协议确认服务（通过 [KEY] 获取）。
 *
 * 内置写操作直接调用学校接口，受校方接口变更或策略限制可能存在操作风险，用户可随时改用原网页办理；严禁自动刷课/抢票/代考。
 */
interface DesktopWriteConsentService {
    val currentVersion: Int

    fun isAccepted(): Boolean

    fun consentSummary(): String

    fun accept()

    fun revoke()

    fun addListener(listener: (Boolean) -> Unit): () -> Unit

    companion object {
        const val DEFAULT_CONSENT_VERSION: Int = 1

        const val RISK_DISCLAIMER_ZH: String =
            "内置写操作直接调用学校接口，受校方接口变更或策略限制可能存在操作风险，用户可随时改用原网页办理；严禁自动刷课/抢票/代考。"

        val KEY: ServiceKey<DesktopWriteConsentService> =
            ServiceKey("hita.desktop.write.consent")
    }
}
