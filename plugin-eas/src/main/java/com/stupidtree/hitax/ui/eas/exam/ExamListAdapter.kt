package com.stupidtree.hitax.ui.eas.exam

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.viewbinding.ViewBinding
import com.stupidtree.hita.eas.R
import com.stupidtree.hita.eas.databinding.ActivityEasExamListItemBinding
import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.style.base.BaseListAdapter
import com.stupidtree.style.base.BaseViewHolder

@SuppressLint("ParcelCreator")
class ExamListAdapter(
    mContext: Context,
    mBeans: MutableList<ExamItem>,
) : BaseListAdapter<ExamItem, ExamListAdapter.SHolder>(mContext, mBeans) {

    var isMemoPredicate: (ExamItem) -> Boolean = { false }

    class SHolder(viewBinding: ActivityEasExamListItemBinding) :
        BaseViewHolder<ActivityEasExamListItemBinding>(viewBinding)

    override fun bindHolder(
        holder: SHolder,
        data: ExamItem?,
        position: Int,
    ) {
        holder.binding.divider2.visibility =
            if (position == mBeans.size - 1) View.GONE else View.VISIBLE

        holder.binding.title.text =
            data?.courseName?.takeIf { it.isNotBlank() } ?: "未知课程"

        if (data != null && ExamSupport.shouldShowExamType(data)) {
            holder.binding.examType.visibility = View.VISIBLE
            holder.binding.examType.text = data.examType
        } else {
            holder.binding.examType.visibility = View.GONE
        }

        holder.binding.memoBadge.visibility =
            if (data != null && isMemoPredicate(data)) View.VISIBLE else View.GONE

        holder.binding.time.text = data?.let(ExamSupport::formatDateAndTime).orEmpty()
        holder.binding.location.text = data?.examLocation?.takeIf { it.isNotBlank() }
            ?: mContext.getString(R.string.eas_exam_location_pending)

        holder.binding.item.setOnClickListener { view ->
            mOnItemClickListener?.onItemClick(data, view, position)
        }
        holder.binding.item.setOnLongClickListener { view ->
            mOnItemLongClickListener?.onItemLongClick(data, view, position) ?: false
        }
    }

    override fun createViewHolder(
        viewBinding: ViewBinding,
        viewType: Int,
    ): SHolder = SHolder(viewBinding as ActivityEasExamListItemBinding)

    override fun getViewBinding(parent: ViewGroup, viewType: Int): ViewBinding =
        ActivityEasExamListItemBinding.inflate(mInflater, parent, false)
}
