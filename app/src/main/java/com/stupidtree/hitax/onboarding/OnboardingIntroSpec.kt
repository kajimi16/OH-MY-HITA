package com.stupidtree.hitax.onboarding

/**
 * 首次启动介绍页的纯 Kotlin 文案与自适应布局规格，便于单测直接断言不截断约束。
 */
data class OnboardingIntroFeature(
    val id: String,
    val title: String,
    val body: String,
)

object OnboardingIntroContent {
    const val BRAND_MONOGRAM = "H"
    const val BRAND_NAME = "OH-MY-HITA"
    const val STEP_BADGE = "首次启动 · 1 分钟"
    const val HERO_CORE_LABEL = "微内核"
    const val HEADLINE = "万物皆插件"
    const val LEAD_BODY =
        "OH-MY-HITA 由微内核和插件组成。每一页、每项服务、每个工具都能被替换，整合包帮你一次搭好顺手的组合。"
    const val PRIMARY_CTA = "选择整合包"
    const val SECONDARY_CTA = "从零开始"
    const val FOOTER_HINT = "之后可在插件市场切换"

    val FEATURES: List<OnboardingIntroFeature> = listOf(
        OnboardingIntroFeature(
            id = "microkernel",
            title = "微内核",
            body = "核心只保留调度与接口，其余能力按需装载。",
        ),
        OnboardingIntroFeature(
            id = "composable",
            title = "按需组合",
            body = "用整合包一键装配页面、服务与工具。",
        ),
        OnboardingIntroFeature(
            id = "switchable",
            title = "随时切换",
            body = "换一个整合包就是换一种用法，不改数据。",
        ),
    )
}

/**
 * 根据可用视口尺寸与系统字体缩放计算介绍页留白与主视觉尺寸：
 * - 常规屏（如 Android 16 412x800dp 扣除系统栏后 ~700dp）下完整容纳三条特性与底部操作，不把第三行挤到截断边缘；
 * - 窄屏或大字体（1.3x–2.0x）下进一步收紧装饰性主视觉与间距，所有文案容器仅用 `minHeight`/`weight(1f)` + 软换行，配合整页纵向滚动保证零截断。
 */
data class OnboardingIntroLayoutSpec(
    val compact: Boolean,
    val horizontalPaddingDp: Int,
    val topPaddingDp: Int,
    val bottomPaddingDp: Int,
    val afterBrandSpacerDp: Int,
    val heroHeightDp: Int,
    val heroGlowSizeDp: Int,
    val heroCoreMinSizeDp: Int,
    val heroTileSizeDp: Int,
    val afterHeroSpacerDp: Int,
    val afterHeadlineSpacerDp: Int,
    val afterLeadSpacerDp: Int,
    val featureGapDp: Int,
    val beforeActionsSpacerDp: Int,
    val betweenActionsSpacerDp: Int,
    val beforeFooterSpacerDp: Int,
    val primaryButtonMinHeightDp: Int,
    val secondaryButtonMinHeightDp: Int,
    val maxCopyLines: Int = Int.MAX_VALUE,
) {
    /** 估算在 1.0x 字体缩放下的内容基准总高度（用于回归断言避免主视觉与留白再次膨胀）。 */
    fun estimatedBaselineContentHeightDp(): Int {
        val brandHeight = 32
        val headlineHeight = 38
        val leadHeight = 64
        val threeFeaturesHeight = 3 * 44 + 2 * featureGapDp
        val footerHeight = 20
        return topPaddingDp +
            brandHeight +
            afterBrandSpacerDp +
            heroHeightDp +
            afterHeroSpacerDp +
            headlineHeight +
            afterHeadlineSpacerDp +
            leadHeight +
            afterLeadSpacerDp +
            threeFeaturesHeight +
            beforeActionsSpacerDp +
            primaryButtonMinHeightDp +
            betweenActionsSpacerDp +
            secondaryButtonMinHeightDp +
            beforeFooterSpacerDp +
            footerHeight +
            bottomPaddingDp
    }

    companion object {
        fun forViewport(
            availableWidthDp: Float,
            availableHeightDp: Float,
            fontScale: Float,
        ): OnboardingIntroLayoutSpec {
            val safeScale = fontScale.coerceAtLeast(0.85f)
            val isLargeFont = safeScale >= 1.3f
            val isCompact = availableHeightDp < 720f || availableWidthDp < 360f || safeScale > 1.15f
            return when {
                isLargeFont -> OnboardingIntroLayoutSpec(
                    compact = true,
                    horizontalPaddingDp = if (availableWidthDp < 360f) 16 else 20,
                    topPaddingDp = 10,
                    bottomPaddingDp = 24,
                    afterBrandSpacerDp = 12,
                    heroHeightDp = 124,
                    heroGlowSizeDp = 112,
                    heroCoreMinSizeDp = 88,
                    heroTileSizeDp = 36,
                    afterHeroSpacerDp = 14,
                    afterHeadlineSpacerDp = 6,
                    afterLeadSpacerDp = 16,
                    featureGapDp = 12,
                    beforeActionsSpacerDp = 20,
                    betweenActionsSpacerDp = 10,
                    beforeFooterSpacerDp = 10,
                    primaryButtonMinHeightDp = 50,
                    secondaryButtonMinHeightDp = 46,
                )
                isCompact -> OnboardingIntroLayoutSpec(
                    compact = true,
                    horizontalPaddingDp = if (availableWidthDp < 360f) 18 else 22,
                    topPaddingDp = 12,
                    bottomPaddingDp = 24,
                    afterBrandSpacerDp = 14,
                    heroHeightDp = 144,
                    heroGlowSizeDp = 128,
                    heroCoreMinSizeDp = 96,
                    heroTileSizeDp = 40,
                    afterHeroSpacerDp = 16,
                    afterHeadlineSpacerDp = 8,
                    afterLeadSpacerDp = 16,
                    featureGapDp = 12,
                    beforeActionsSpacerDp = 20,
                    betweenActionsSpacerDp = 10,
                    beforeFooterSpacerDp = 10,
                    primaryButtonMinHeightDp = 50,
                    secondaryButtonMinHeightDp = 46,
                )
                else -> OnboardingIntroLayoutSpec(
                    compact = false,
                    horizontalPaddingDp = 24,
                    topPaddingDp = 12,
                    bottomPaddingDp = 20,
                    afterBrandSpacerDp = 14,
                    heroHeightDp = 156,
                    heroGlowSizeDp = 140,
                    heroCoreMinSizeDp = 100,
                    heroTileSizeDp = 42,
                    afterHeroSpacerDp = 18,
                    afterHeadlineSpacerDp = 8,
                    afterLeadSpacerDp = 18,
                    featureGapDp = 14,
                    beforeActionsSpacerDp = 20,
                    betweenActionsSpacerDp = 10,
                    beforeFooterSpacerDp = 10,
                    primaryButtonMinHeightDp = 52,
                    secondaryButtonMinHeightDp = 48,
                )
            }
        }
    }
}
