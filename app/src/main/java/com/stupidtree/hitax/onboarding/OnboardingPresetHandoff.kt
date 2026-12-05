package com.stupidtree.hitax.onboarding

internal fun isAppliedOnboardingPreset(appliedId: String?, committedId: String?): Boolean =
    !appliedId.isNullOrBlank() && appliedId == committedId

/** 列表「可见」包含底端被裁切的条目，只有完整显示才无需滚动。 */
internal fun presetNeedsScroll(offset: Int?, size: Int?, viewportStart: Int, viewportEnd: Int): Boolean =
    offset == null || size == null || offset < viewportStart || offset + size > viewportEnd
