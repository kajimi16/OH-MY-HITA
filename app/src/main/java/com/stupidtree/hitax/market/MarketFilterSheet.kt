package com.stupidtree.hitax.market

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.stupidtree.hitax.R
import com.stupidtree.hitax.databinding.SheetMarketFiltersBinding

/**
 * 筛选面板。筛选值只在“应用”时回调，取消不会改变当前列表。
 */
class MarketFilterSheet(
    context: Context,
    private val tab: MarketTab,
    private val current: MarketFilters,
    private val onApply: (MarketFilters) -> Unit,
) : BottomSheetDialog(context) {

    private val binding = SheetMarketFiltersBinding.inflate(layoutInflater)
    private var kind = current.normalized(tab).kind
    private var status = current.normalized(tab).status
    private var trust = current.normalized(tab).trust

    init {
        setContentView(binding.root)
        renderChips()
        binding.filterReset.setOnClickListener {
            kind = MarketKind.ALL
            status = MarketStatus.ALL
            trust = MarketTrustFilter.ALL
            renderChips()
        }
        binding.filterApply.setOnClickListener {
            dismiss()
            onApply(MarketFilters(kind, status, trust).normalized(tab))
        }
    }

    private fun renderChips() {
        binding.typeGroup.removeAllViews()
        typeOptions().forEach { option ->
            addChip(binding.typeGroup, typeLabel(option.first), option.first == kind) {
                kind = option.first
                renderChips()
            }
        }
        val statuses = statusOptions()
        val showStatus = statuses.size > 1
        binding.statusLabel.visibility = if (showStatus) View.VISIBLE else View.GONE
        binding.statusGroup.visibility = if (showStatus) View.VISIBLE else View.GONE
        binding.statusGroup.removeAllViews()
        if (showStatus) {
            statuses.forEach { option ->
                addChip(binding.statusGroup, statusLabel(option.first), option.first == status) {
                    status = option.first
                    renderChips()
                }
            }
        }
        binding.trustGroup.removeAllViews()
        trustOptions().forEach { option ->
            val checked = option == trust
            val (bgRes, fgRes) = trustChipColors(option, checked)
            addChip(
                group = binding.trustGroup,
                label = trustLabel(option),
                checked = checked,
                bgColorRes = bgRes,
                fgColorRes = fgRes,
            ) {
                trust = option
                renderChips()
            }
        }
    }

    private fun addChip(
        group: ChipGroup,
        label: String,
        checked: Boolean,
        bgColorRes: Int = if (checked) R.color.market_chip_checked_bg else R.color.market_chip_bg,
        fgColorRes: Int = if (checked) R.color.market_chip_checked_fg else R.color.market_chip_fg,
        onClick: () -> Unit,
    ) {
        val bgColor = ContextCompat.getColor(context, bgColorRes)
        val fgColor = ContextCompat.getColor(context, fgColorRes)
        val chip = Chip(context).apply {
            text = label
            isCheckable = true
            isChecked = checked
            textSize = 13f
            minHeight = dp(36)
            chipBackgroundColor = ColorStateList.valueOf(bgColor)
            setTextColor(fgColor)
            checkedIconTint = ColorStateList.valueOf(fgColor)
            setOnClickListener { onClick() }
        }
        group.addView(chip)
    }

    private fun trustOptions(): List<MarketTrustFilter> = listOf(
        MarketTrustFilter.ALL,
        MarketTrustFilter.OFFICIAL,
        MarketTrustFilter.VERIFIED,
        MarketTrustFilter.COMMUNITY,
    )

    private fun trustChipColors(option: MarketTrustFilter, checked: Boolean): Pair<Int, Int> {
        if (!checked) return R.color.market_chip_bg to R.color.market_chip_fg
        return when (option) {
            MarketTrustFilter.ALL -> R.color.market_chip_checked_bg to R.color.market_chip_checked_fg
            MarketTrustFilter.OFFICIAL -> R.color.market_trust_official_bg to R.color.market_trust_official_fg
            MarketTrustFilter.VERIFIED -> R.color.market_trust_verified_bg to R.color.market_trust_verified_fg
            MarketTrustFilter.COMMUNITY -> R.color.market_trust_community_bg to R.color.market_trust_community_fg
        }
    }

    private fun trustLabel(option: MarketTrustFilter): String = when (option) {
        MarketTrustFilter.ALL -> context.getString(R.string.market_filter_all)
        MarketTrustFilter.OFFICIAL -> context.getString(R.string.market_trust_tier_official)
        MarketTrustFilter.VERIFIED -> context.getString(R.string.market_trust_tier_verified)
        MarketTrustFilter.COMMUNITY -> context.getString(R.string.market_trust_tier_community)
    }

    private fun typeOptions(): List<Pair<MarketKind, Int>> = when (tab) {
        MarketTab.EXPLORE -> listOf(
            MarketKind.ALL to 0,
            MarketKind.PRESET to 0,
            MarketKind.UI to 0,
            MarketKind.DEX to 0,
        )
        MarketTab.INSTALLED -> listOf(
            MarketKind.ALL to 0,
            MarketKind.UI to 0,
            MarketKind.DEX to 0,
            MarketKind.BUILTIN to 0,
            MarketKind.APK to 0,
        )
        MarketTab.UPDATES -> listOf(MarketKind.ALL to 0, MarketKind.UI to 0, MarketKind.DEX to 0)
    }

    private fun statusOptions(): List<Pair<MarketStatus, Int>> = when (tab) {
        MarketTab.EXPLORE -> listOf(
            MarketStatus.ALL to 0,
            MarketStatus.AVAILABLE to 0,
            MarketStatus.INSTALLED to 0,
            MarketStatus.UPDATES to 0,
        )
        MarketTab.INSTALLED -> listOf(
            MarketStatus.ALL to 0,
            MarketStatus.ENABLED to 0,
            MarketStatus.DISABLED to 0,
            MarketStatus.UPDATES to 0,
        )
        MarketTab.UPDATES -> listOf(MarketStatus.ALL to 0)
    }

    private fun typeLabel(kind: MarketKind): String = when (kind) {
        MarketKind.ALL -> context.getString(R.string.market_filter_all)
        MarketKind.PRESET -> context.getString(R.string.market_kind_preset)
        MarketKind.UI -> context.getString(R.string.market_kind_ui)
        MarketKind.DEX -> context.getString(R.string.market_kind_dex)
        MarketKind.BUILTIN -> context.getString(R.string.market_kind_builtin)
        MarketKind.APK -> context.getString(R.string.market_kind_apk)
    }

    private fun statusLabel(status: MarketStatus): String = when (status) {
        MarketStatus.ALL -> context.getString(R.string.market_filter_all)
        MarketStatus.AVAILABLE -> context.getString(R.string.market_status_available)
        MarketStatus.INSTALLED -> context.getString(R.string.market_status_installed)
        MarketStatus.UPDATES -> context.getString(R.string.market_status_update)
        MarketStatus.ENABLED -> context.getString(R.string.market_status_enabled)
        MarketStatus.DISABLED -> context.getString(R.string.market_status_disabled)
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
