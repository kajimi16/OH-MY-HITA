package com.stupidtree.hita.desktop

import com.stupidtree.hita.desktop.data.DesktopConfig

internal data class DesktopWindowBounds(
    val widthDp: Int,
    val heightDp: Int,
) {
    fun normalizedNormal(): DesktopWindowBounds = DesktopWindowBounds(
        widthDp = if (widthDp <= 0) {
            DesktopConfig.DEFAULT_WINDOW_WIDTH_DP
        } else {
            widthDp.coerceIn(DesktopConfig.MIN_WINDOW_WIDTH_DP, DesktopConfig.MAX_WINDOW_WIDTH_DP)
        },
        heightDp = if (heightDp <= 0) {
            DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP
        } else {
            heightDp.coerceIn(DesktopConfig.MIN_WINDOW_HEIGHT_DP, DesktopConfig.MAX_WINDOW_HEIGHT_DP)
        },
    )

    fun normalizedCompact(): DesktopWindowBounds = DesktopWindowBounds(
        widthDp = if (widthDp <= 0) {
            DEFAULT_COMPACT_WINDOW_WIDTH_DP
        } else {
            widthDp.coerceIn(MIN_COMPACT_WINDOW_WIDTH_DP, MAX_COMPACT_WINDOW_WIDTH_DP)
        },
        heightDp = if (heightDp <= 0) {
            DEFAULT_COMPACT_WINDOW_HEIGHT_DP
        } else {
            heightDp.coerceIn(MIN_COMPACT_WINDOW_HEIGHT_DP, MAX_COMPACT_WINDOW_HEIGHT_DP)
        },
    )

    companion object {
        const val DEFAULT_COMPACT_WINDOW_WIDTH_DP = 380
        const val DEFAULT_COMPACT_WINDOW_HEIGHT_DP = 560
        const val MIN_COMPACT_WINDOW_WIDTH_DP = 340
        const val MIN_COMPACT_WINDOW_HEIGHT_DP = 420
        const val MAX_COMPACT_WINDOW_WIDTH_DP = 520
        const val MAX_COMPACT_WINDOW_HEIGHT_DP = 960

        val DEFAULT_COMPACT = DesktopWindowBounds(
            widthDp = DEFAULT_COMPACT_WINDOW_WIDTH_DP,
            heightDp = DEFAULT_COMPACT_WINDOW_HEIGHT_DP,
        )
        val MIN_COMPACT = DesktopWindowBounds(
            widthDp = MIN_COMPACT_WINDOW_WIDTH_DP,
            heightDp = MIN_COMPACT_WINDOW_HEIGHT_DP,
        )
        val MIN_NORMAL = DesktopWindowBounds(
            widthDp = DesktopConfig.MIN_WINDOW_WIDTH_DP,
            heightDp = DesktopConfig.MIN_WINDOW_HEIGHT_DP,
        )
    }
}

/**
 * 纯 JVM 窗口置顶（Always-on-Top）与「今日日程」紧凑小窗状态机。
 *
 * 契约：
 * - 进入紧凑小窗时保存当前正常窗口宽高、标签页、插件面板与置顶前状态，并将窗口收拢至紧凑尺寸且开启置顶。
 * - 退出紧凑小窗时精确恢复进入前的正常窗口宽高与标签页/面板，避免小窗尺寸污染持久化配置。
 * - 紧凑小窗期间拖动缩放仅更新 [compactBounds]，不覆盖 [normalBounds]。
 */
internal data class DesktopWindowPinState(
    val alwaysOnTop: Boolean = false,
    val compactPinMode: Boolean = false,
    val normalBounds: DesktopWindowBounds = DesktopWindowBounds(
        DesktopConfig.DEFAULT_WINDOW_WIDTH_DP,
        DesktopConfig.DEFAULT_WINDOW_HEIGHT_DP,
    ),
    val compactBounds: DesktopWindowBounds = DesktopWindowBounds.DEFAULT_COMPACT,
    val normalTab: Int = DesktopConfig.DEFAULT_TAB,
    val normalPanelId: String? = null,
    val normalAlwaysOnTopBeforeCompact: Boolean = false,
) {
    fun activeBounds(): DesktopWindowBounds =
        if (compactPinMode) compactBounds.normalizedCompact() else normalBounds.normalizedNormal()

    fun minimumWindowBounds(): DesktopWindowBounds =
        if (compactPinMode) DesktopWindowBounds.MIN_COMPACT else DesktopWindowBounds.MIN_NORMAL

    fun enterCompactPin(
        currentBounds: DesktopWindowBounds? = null,
        currentTab: Int = normalTab,
        currentPanelId: String? = normalPanelId,
    ): DesktopWindowPinState {
        if (compactPinMode) {
            return if (alwaysOnTop) this else copy(alwaysOnTop = true)
        }
        val savedBounds = (currentBounds ?: normalBounds).normalizedNormal()
        val savedTab = currentTab.takeIf { it in DesktopConfig.VALID_TAB_RANGE } ?: DesktopConfig.DEFAULT_TAB
        return copy(
            alwaysOnTop = true,
            compactPinMode = true,
            normalBounds = savedBounds,
            normalTab = savedTab,
            normalPanelId = currentPanelId,
            normalAlwaysOnTopBeforeCompact = alwaysOnTop,
        )
    }

    fun exitCompactPin(): DesktopWindowPinState {
        if (!compactPinMode) return this
        val restoredAlwaysOnTop = if (alwaysOnTop) normalAlwaysOnTopBeforeCompact else false
        return copy(
            alwaysOnTop = restoredAlwaysOnTop,
            compactPinMode = false,
        )
    }

    fun toggleCompactPin(
        currentBounds: DesktopWindowBounds? = null,
        currentTab: Int = normalTab,
        currentPanelId: String? = normalPanelId,
    ): DesktopWindowPinState = if (compactPinMode) {
        exitCompactPin()
    } else {
        enterCompactPin(currentBounds, currentTab, currentPanelId)
    }

    fun setAlwaysOnTop(enabled: Boolean): DesktopWindowPinState = copy(
        alwaysOnTop = enabled,
        normalAlwaysOnTopBeforeCompact = if (compactPinMode && !enabled) false else normalAlwaysOnTopBeforeCompact,
    )

    fun toggleAlwaysOnTop(): DesktopWindowPinState = setAlwaysOnTop(!alwaysOnTop)

    fun recordWindowResized(widthDp: Int, heightDp: Int): DesktopWindowPinState {
        if (widthDp <= 0 || heightDp <= 0) return this
        return if (compactPinMode) {
            copy(compactBounds = DesktopWindowBounds(widthDp, heightDp).normalizedCompact())
        } else {
            copy(normalBounds = DesktopWindowBounds(widthDp, heightDp).normalizedNormal())
        }
    }

    companion object {
        fun fromConfig(
            config: DesktopConfig,
            initialTab: Int,
            initialPanelId: String? = null,
            forceCompactPin: Boolean = false,
        ): DesktopWindowPinState {
            val normalized = config.normalized()
            val base = DesktopWindowPinState(
                alwaysOnTop = normalized.alwaysOnTop,
                compactPinMode = normalized.compactPinMode,
                normalBounds = DesktopWindowBounds(
                    widthDp = normalized.windowWidthDp,
                    heightDp = normalized.windowHeightDp,
                ),
                normalTab = initialTab.takeIf { it in DesktopConfig.VALID_TAB_RANGE } ?: DesktopConfig.DEFAULT_TAB,
                normalPanelId = initialPanelId,
                normalAlwaysOnTopBeforeCompact = false,
            )
            return if (forceCompactPin) {
                base.enterCompactPin(
                    currentBounds = base.normalBounds,
                    currentTab = base.normalTab,
                    currentPanelId = base.normalPanelId,
                )
            } else {
                base
            }
        }
    }
}
