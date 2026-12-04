package com.stupidtree.hitax.market

import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.stupidtree.hitax.R

/**
 * 统一渲染三级信任徽章（官方 / 认证社区 / 社区），自动适配深浅色主题。
 */
object TrustBadgeBinder {

    fun bind(view: TextView, tier: TrustTier?) {
        if (tier == null) {
            view.visibility = View.GONE
            return
        }
        val context = view.context
        val (labelRes, bgRes, fgRes) = when (tier) {
            TrustTier.OFFICIAL -> Triple(
                R.string.market_trust_tier_official,
                R.color.market_trust_official_bg,
                R.color.market_trust_official_fg,
            )
            TrustTier.VERIFIED -> Triple(
                R.string.market_trust_tier_verified,
                R.color.market_trust_verified_bg,
                R.color.market_trust_verified_fg,
            )
            TrustTier.COMMUNITY -> Triple(
                R.string.market_trust_tier_community,
                R.color.market_trust_community_bg,
                R.color.market_trust_community_fg,
            )
        }
        view.text = context.getString(labelRes)
        view.setTextColor(ContextCompat.getColor(context, fgRes))
        val radius = 8f * context.resources.displayMetrics.density
        view.background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(ContextCompat.getColor(context, bgRes))
        }
        view.visibility = View.VISIBLE
    }
}
