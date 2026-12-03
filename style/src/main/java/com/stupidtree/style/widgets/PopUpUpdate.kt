package com.stupidtree.style.widgets

import android.text.TextUtils
import android.view.View
import androidx.annotation.StringRes
import com.stupidtree.style.R
import com.stupidtree.style.databinding.DialogBottomTextBinding
import com.stupidtree.style.databinding.DialogBottomUpdateBinding

/**
 * 圆角的文本框底部弹窗
 */
class PopUpUpdate : TransparentBottomSheetDialog<DialogBottomUpdateBinding>() {


    @StringRes
    var init_title: Int? = null
    private var init_text: String? = null
    var onActionListener: OnActionListener? = null

    interface OnActionListener {
        fun onConfirm()
        fun onCancel()
        fun onSkip()

        /**
         * 返回键 / 点击外部关闭，且没有点过任何按钮。
         * 默认与「取消」同义，调用方不必单独实现。
         */
        fun onDismissed() {
            onCancel()
        }
    }

    /** 是否已经通过按钮处理过本次弹窗（确认 / 跳过 / 取消）。 */
    private var actionHandled = false

    override fun onDismiss(dialog: android.content.DialogInterface) {
        // 返回键、点空白处等"没点按钮"的关闭，也算一次取消。
        if (!actionHandled) onActionListener?.onDismissed()
        super.onDismiss(dialog)
    }

    override fun onStart() {
        super.onStart()
        // 更新日志可能很长：让弹窗展开到 85% 高度，正文区域支持双向嵌套滚动，
        // 保证底部三个按钮始终在屏幕内。
        val bottomSheet = (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)
            ?.findViewById<android.widget.FrameLayout>(com.google.android.material.R.id.design_bottom_sheet)
        if (bottomSheet != null) {
            val maxHeight = (resources.displayMetrics.heightPixels * 0.85f).toInt()
            bottomSheet.layoutParams = bottomSheet.layoutParams.apply { height = maxHeight }
            bottomSheet.requestLayout()
            com.google.android.material.bottomsheet.BottomSheetBehavior.from(bottomSheet).apply {
                peekHeight = maxHeight
                isFitToContents = true
                skipCollapsed = true
                state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
            }
        }
        binding.textContainer.isNestedScrollingEnabled = true
        binding.text.requestFocus()
    }

    fun setTitle(@StringRes title: Int): PopUpUpdate {
        init_title = title
        return this
    }

    fun setDialogCancelable(cancelable: Boolean): PopUpUpdate {
        isCancelable = cancelable
        return this
    }

    fun setText(text: String?): PopUpUpdate {
        init_text = text
        return this
    }

    fun setOnActionListener(lis: OnActionListener): PopUpUpdate {
        this.onActionListener = lis
        return this
    }


    override fun initViews(v: View) {
        if (init_title != null) {
            binding.title.setText(init_title!!)
        }
        val markdown = init_text
        if (!markdown.isNullOrEmpty()) {
            // 更新日志来自 GitHub Release 正文，按 Markdown 渲染
            io.noties.markwon.Markwon.create(requireContext()).setMarkdown(binding.text, markdown)
            binding.text.movementMethod = android.text.method.LinkMovementMethod.getInstance()
            binding.text.visibility = View.VISIBLE
        } else {
            binding.text.movementMethod = null
            binding.text.visibility = View.GONE
        }
        if (isCancelable) {
            binding.cancel.visibility = View.VISIBLE
        } else {
            binding.cancel.visibility = View.GONE
        }
        binding.skip.setOnClickListener {
            actionHandled = true
            onActionListener?.onSkip()
            dismiss()
        }
        binding.cancel.setOnClickListener {
            actionHandled = true
            onActionListener?.onCancel()
            dismiss()
        }
        binding.confirm.setOnClickListener {
            actionHandled = true
            onActionListener?.onConfirm()
            dismiss()
        }
    }


    override fun getLayoutId(): Int {
        return R.layout.dialog_bottom_update
    }

    override fun initViewBinding(v: View): DialogBottomUpdateBinding{
        return DialogBottomUpdateBinding.bind(v)
    }
}