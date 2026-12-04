package com.stupidtree.hitax.market

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.stupidtree.hitax.R
import com.stupidtree.hitax.databinding.ItemMarketSourceBinding
import com.stupidtree.hitax.databinding.SheetMarketSourcesBinding

/**
 * 多源聚合管理面板。
 *
 * 默认官方源始终启用（`sourcePriority = 0`）且不可删除；
 * 自定义源可逐个开关或删除，刷新由市场 Fragment 负责。
 */
class MarketSourcesSheet(
    context: Context,
    private val sources: List<MarketSource>,
    private val status: String?,
    private val listener: Listener,
) : BottomSheetDialog(context) {

    interface Listener {
        fun onToggle(source: MarketSource, enabled: Boolean)
        fun onRemove(source: MarketSource)
        fun onAdd()
        fun onImportLocal()
    }

    private val binding = SheetMarketSourcesBinding.inflate(layoutInflater)
    private var enabledCount = sources.countIndexed { index, source -> index == 0 || source.enabled }

    init {
        setContentView(binding.root)
        binding.sourceToolbar.setNavigationOnClickListener { dismiss() }
        updateStatusText()
        sources.forEachIndexed { index, source ->
            val isDefault = index == 0
            val row = ItemMarketSourceBinding.inflate(
                LayoutInflater.from(context),
                binding.sourceContainer,
                false,
            )
            row.sourceName.text = source.name
            row.sourceUrl.text = source.url.ifBlank {
                context.getString(R.string.market_source_internal)
            }
            if (isDefault) {
                row.sourceCurrent.setText(R.string.market_source_always_enabled)
                row.sourceCurrent.visibility = View.VISIBLE
                row.sourceToggle.visibility = View.GONE
                row.sourceRemove.visibility = View.GONE
                row.sourceRoot.isClickable = false
                row.sourceRoot.isFocusable = false
            } else {
                row.sourceCurrent.visibility = View.GONE
                row.sourceToggle.visibility = View.VISIBLE
                row.sourceToggle.isChecked = source.enabled
                row.sourceToggle.contentDescription = context.getString(
                    R.string.market_source_toggle_content_description,
                    source.name,
                )
                row.sourceToggle.setOnCheckedChangeListener { _, checked ->
                    enabledCount += if (checked) 1 else -1
                    updateStatusText()
                    listener.onToggle(source, checked)
                }
                row.sourceRoot.setOnClickListener {
                    row.sourceToggle.toggle()
                }
                row.sourceRemove.visibility = View.VISIBLE
                row.sourceRemove.setOnClickListener {
                    dismiss()
                    listener.onRemove(source)
                }
            }
            binding.sourceContainer.addView(row.root)
        }
        binding.sourceAdd.setOnClickListener {
            dismiss()
            listener.onAdd()
        }
        binding.sourceImportLocal.setOnClickListener {
            dismiss()
            listener.onImportLocal()
        }
        setOnShowListener {
            behavior.isFitToContents = false
            behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            behavior.skipCollapsed = true
            window?.setLayout(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
    }

    private fun updateStatusText() {
        binding.sourceStatus.text = buildString {
            append(context.getString(R.string.market_source_enabled_count, enabledCount.coerceAtLeast(1)))
            status?.takeIf { it.isNotBlank() }?.let {
                append(" · ")
                append(it)
            }
        }
    }

    private inline fun <T> List<T>.countIndexed(predicate: (Int, T) -> Boolean): Int {
        var total = 0
        forEachIndexed { idx, item -> if (predicate(idx, item)) total++ }
        return total
    }
}
