package com.stupidtree.hitax.ui.main.navigation

import com.stupidtree.hitax.HitaServices
import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.view.View
import com.bumptech.glide.Glide
import com.stupidtree.hitax.R
import com.stupidtree.hitax.databinding.FragmentNavigationBinding
import com.stupidtree.style.base.BaseFragment
import com.stupidtree.hitax.utils.ActivityUtils
import com.stupidtree.hitax.utils.ImageUtils
import com.stupidtree.stupiduser.data.repository.LocalUserRepository
import com.stupidtree.style.widgets.PopUpText
import com.stupidtree.hitax.data.source.preference.CourseReminderStore
import com.stupidtree.hitax.livecourse.LiveCourseSettings
import com.stupidtree.hitax.data.work.CourseReminderScheduler
import com.stupidtree.hitax.utils.IcsImportUtils
import com.stupidtree.hitax.plugin.EasContracts
import android.content.Intent
import android.net.Uri
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.google.android.material.color.MaterialColors
import com.stupidtree.hita.api.FeedbackService
import com.stupidtree.hitax.HApplication
import com.stupidtree.hitax.shell.MoreFeedbackSettings

class NavigationFragment : BaseFragment<NavigationViewModel, FragmentNavigationBinding>() {

    // ICS 文件选择器
    private val selectIcsLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        uri?.let { importICS(it) }
    }
    
    override fun getViewModelClass(): Class<NavigationViewModel> {
        return NavigationViewModel::class.java
    }

    override fun initViews(view: View) {
        bindFeedbackSettings()
        viewModel.recentTimetableLiveData.observe(this) {
            if (it == null) {
                binding?.recentSubtitle?.setText(R.string.none)
            } else {
                binding?.recentSubtitle?.text = it.name
            }
        }
        viewModel.timetableCountLiveData.observe(this) {
            if (it == 0) {
                binding?.timetableSubtitle?.setText(R.string.no_timetable)
            } else {
                binding?.timetableSubtitle?.text = getString(R.string.timetable_count_format, it)
            }

        }
        binding?.cardTimetable?.setOnClickListener {
            ActivityUtils.startTimetableManager(requireContext())
        }
        binding?.cardRecentTimetable?.setOnClickListener {
            viewModel.recentTimetableLiveData.value?.let {
                ActivityUtils.startTimetableDetailActivity(requireContext(), it.id)
            }
        }
        binding?.cardImport?.setOnClickListener {
            EasContracts.ui(requireContext())?.openImportTimetable(requireActivity())
        }
        binding?.cardEmptyClassroom?.setOnClickListener {
            EasContracts.ui(requireContext())?.openClassroom(requireActivity())
        }
        binding?.cardScores?.setOnClickListener {
            EasContracts.ui(requireContext())?.openScores(requireActivity())
        }
        binding?.cardSubjects?.setOnClickListener {
            EasContracts.ui(requireContext())?.openExam(requireActivity())
        }
        binding?.cardWebLogin?.setOnClickListener {
            startActivity(
                Intent().setClassName(
                    requireContext(),
                    "com.stupidtree.hitax.ui.eas.login.ShenzhenWebLoginActivity",
                )
            )
        }
        binding?.cardCourseLookup?.setOnClickListener {
            com.stupidtree.hitax.HitaServices.resourceUi(requireContext())
                ?.openSearch(requireContext(), null, submit = false)
        }
        binding?.cardCourseSubmitPr?.setOnClickListener {
            com.stupidtree.hitax.HitaServices.resourceUi(requireContext())
                ?.openSearch(requireContext(), null, submit = true)
        }
        
        binding?.cardNotificationChannels?.setOnClickListener {
            startActivity(Intent(
                requireContext(), com.stupidtree.hitax.reminder.NotificationPreferencesActivity::class.java,
            ))
        }

        // 课程提醒开关
        val reminderStore = CourseReminderStore.getInstance(requireContext())
        fun updateReminderSubtitle() {
            binding?.courseReminderSubtitle?.text = getString(
                R.string.course_reminder_lead_summary, reminderStore.getReminderMinutes(),
            )
        }
        updateReminderSubtitle()
        binding?.switchCourseReminder?.isChecked = reminderStore.isEnabled()
        binding?.switchCourseReminder?.setOnCheckedChangeListener { _, isChecked ->
            reminderStore.setEnabled(isChecked)
            CourseReminderScheduler.autoSchedule(requireContext())
            val msg = if (isChecked) "课程提醒已开启" else "课程提醒已关闭"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
        binding?.cardCourseReminder?.setOnClickListener {
            val options = CourseReminderStore.REMINDER_MINUTE_OPTIONS
            var selected = options.indexOf(reminderStore.getReminderMinutes())
            val labels = options.map { minutes: Int ->
                getString(R.string.course_reminder_lead_option, minutes)
            }.toTypedArray()
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.course_reminder_lead_title)
                .setSingleChoiceItems(labels, selected) { _, which -> selected = which }
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    options.getOrNull(selected)?.let { minutes ->
                        if (minutes != reminderStore.getReminderMinutes()) {
                            reminderStore.setReminderMinutes(minutes)
                            CourseReminderScheduler.refreshStart(requireContext())
                        }
                        updateReminderSubtitle()
                    }
                }
                .show()
        }

        // 直播课全局开关：关闭后只保留条目数据，闹钟触发不再拉起前台守护
        binding?.switchLiveCourse?.isChecked = LiveCourseSettings.isEnabled(requireContext())
        binding?.switchLiveCourse?.setOnCheckedChangeListener { _, isChecked ->
            if (LiveCourseSettings.isEnabled(requireContext()) == isChecked) return@setOnCheckedChangeListener
            LiveCourseSettings.setEnabled(requireContext(), isChecked)
            val msg = if (isChecked) "直播课守护已开启" else "直播课守护已关闭"
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
        }
        binding?.liveCourseSubtitle?.text = "课前倒计时、课中进度与通知权限"
        binding?.cardLiveCourse?.setOnClickListener {
            com.stupidtree.hitax.livecourse.LiveCourseSettingsActivity.open(requireContext())
        }
        
        // ICS 导入
        binding?.cardIcsImport?.setOnClickListener {
            selectIcsLauncher.launch(IcsImportUtils.pickerMimeTypes())
        }
    }

    private fun bindFeedbackSettings() {
        val hostView = binding?.feedbackSettings ?: return
        val feedback = (requireContext().applicationContext as? HApplication)
            ?.pluginHost?.service(FeedbackService.KEY)
        if (feedback == null) {
            hostView.visibility = View.GONE
            return
        }
        hostView.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        hostView.setContent {
            val base = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
            val scheme = base.copy(
                primary = Color(MaterialColors.getColor(hostView, com.google.android.material.R.attr.colorPrimary, 0xff5b62ce.toInt())),
                onSurface = Color(MaterialColors.getColor(hostView, android.R.attr.textColorPrimary, 0xff202124.toInt())),
                onSurfaceVariant = Color(MaterialColors.getColor(hostView, android.R.attr.textColorSecondary, 0xff565964.toInt())),
            )
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(LocalContentColor provides scheme.onSurface) {
                    Column { MoreFeedbackSettings(feedback) }
                }
            }
        }
    }

    /** 功能中心直接列出所有已启用的运行时界面插件，避免只从市场卡片进入。 */
    @SuppressLint("SetTextI18n")
    private fun renderInstalledPlugins() {
        val container = binding?.pluginEntries ?: return
        container.removeAllViews()
        val plugins = com.stupidtree.hitax.uiplugin.UiPluginManager(requireContext())
            .installed()
            .filter { it.enabled }
            .sortedBy { it.name }
        binding?.pluginEntriesCard?.visibility = if (plugins.isEmpty()) View.GONE else View.VISIBLE
        val density = resources.displayMetrics.density
        plugins.forEach { plugin ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding((16 * density).toInt(), (10 * density).toInt(), (16 * density).toInt(), (10 * density).toInt())
                isClickable = true
                isFocusable = true
                val out = android.util.TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)) {
                    foreground = androidx.core.content.ContextCompat.getDrawable(context, out.resourceId)
                }
            }
            val title = TextView(requireContext()).apply {
                text = "${plugin.name}  v${plugin.version}"
                textSize = 15f
                val out = android.util.TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.textColorPrimary, out, true)) {
                    setTextColor(out.data)
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val arrow = TextView(requireContext()).apply {
                text = "›"
                textSize = 22f
                val out = android.util.TypedValue()
                if (context.theme.resolveAttribute(android.R.attr.textColorSecondary, out, true)) {
                    setTextColor(out.data)
                }
            }
            row.addView(title)
            row.addView(arrow)
            row.setOnClickListener {
                startActivity(
                    Intent(requireContext(), com.stupidtree.hitax.uiplugin.PluginUiActivity::class.java)
                        .putExtra(com.stupidtree.hitax.uiplugin.PluginUiActivity.EXTRA_PLUGIN_ID, plugin.id)
                )
            }
            container.addView(row)
        }
    }

    @SuppressLint("SetTextI18n")
    override fun onResume() {
        super.onResume()
        val enabled = context?.let(LiveCourseSettings::isEnabled) ?: return
        binding?.switchLiveCourse?.isChecked = enabled
    }

    override fun onStart() {
        super.onStart()
        viewModel.startRefresh()
        renderInstalledPlugins()

        LocalUserRepository.getInstance(requireContext()).getLoggedInUser().let {
            if (it.isValid()) { //如果已登录
                //装载头像
                binding?.avatar?.let { it1 ->
                    com.stupidtree.stupiduser.util.ImageUtils.loadAvatarInto(
                        requireContext(),
                        it.avatar,
                        it1
                    )
                }
                binding?.avatar?.let { it1 ->
                    com.stupidtree.stupiduser.util.ImageUtils.loadAvatarInto(
                        requireContext(),
                        it.avatar,
                        it1
                    )
                }
                //设置各种文字
                binding?.username?.text = it.username
                binding?.nickname?.text = it.nickname
                binding?.userCard?.setOnClickListener { _ ->
                    ActivityUtils.startProfileActivity(
                        requireContext(),
                        it.id,
                        binding?.avatar
                    )
                }
            } else {
                //未登录的信息显示
                val easAccount = EasContracts.account(requireContext())
                val easName = easAccount.displayName
                if (easName != null) {
                    binding?.username?.text = easName
                    binding?.nickname?.text = easAccount.subtitle
                } else {
                    binding?.username?.setText(R.string.eas_account_not_logged_in_title)
                    binding?.nickname?.setText(R.string.eas_account_not_logged_in_subtitle)
                }
                binding?.avatar?.setImageResource(R.drawable.place_holder_avatar)
                binding?.userCard?.setOnClickListener {
                    EasContracts.ui(requireContext())?.ensureLogin(requireActivity()) { result ->
                        if (result.success) refreshEasState()
                    }
                }
            }
        }
        refreshEasState()
    }

    private fun refreshEasState() {
        val easAccount = EasContracts.account(requireContext())
        val name = easAccount.displayName
        if (name != null) {
            binding?.easTitle?.text = "教务登录为 $name"
            binding?.easDot?.imageTintList = ColorStateList.valueOf(getColorPrimary())
            binding?.easAvatar?.let { ImageUtils.loadEASPictureInto(easAccount.avatarUrl ?: "", it) }
            binding?.easActionIcon?.setOnClickListener {
                PopUpText().setTitle(R.string.menu_logout_jw).setOnConfirmListener(object : PopUpText.OnConfirmListener {
                    override fun OnConfirm() {
                        EasContracts.session(requireContext())?.logout()
                        refreshEasState()
                    }
                }).show(parentFragmentManager, "logout")
            }
            binding?.easActionIcon?.visibility = View.VISIBLE
            binding?.easLayout?.isClickable = false
        } else {
            binding?.easTitle?.text = "未登录教务"
            binding?.easDot?.imageTintList = ColorStateList.valueOf(getColorPrimaryDisabled())
            binding?.easActionIcon?.visibility = View.INVISIBLE
            binding?.easLayout?.isClickable = true
            binding?.easLayout?.setOnClickListener {
                EasContracts.ui(requireContext())?.ensureLogin(requireActivity()) { result ->
                    if (result.success) refreshEasState()
                }
            }
        }
    }

    override fun initViewBinding(): FragmentNavigationBinding {
        return FragmentNavigationBinding.inflate(layoutInflater)
    }
    
    /**
     * 导入 ICS 文件
     */
    private fun importICS(uri: Uri) {
        val context = requireContext()

        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // SAF URI may not support persistable read permission across providers.
        }

        try {
            val inputStream = context.contentResolver.openInputStream(uri)
            if (inputStream == null) {
                Toast.makeText(context, "无法读取所选 ICS 文件", Toast.LENGTH_SHORT).show()
                return
            }
            val timetableRepo = HitaServices.timetable(context.applicationContext as android.app.Application)

            timetableRepo.importFromICSAsNewTimetable(
                inputStream,
                IcsImportUtils.getDisplayName(context, uri)
            )
                .observe(this) { result ->
                    when (result.state) {
                        com.stupidtree.component.data.DataState.STATE.SUCCESS -> {
                            val importResult = result.data ?: return@observe
                            Toast.makeText(
                                context,
                                "已创建课表“${importResult.timetableName}”，导入 ${importResult.importedCount} 个课程",
                                Toast.LENGTH_SHORT
                            ).show()
                            ActivityUtils.startTimetableDetailActivity(
                                context,
                                importResult.timetableId
                            )
                        }
                        com.stupidtree.component.data.DataState.STATE.FETCH_FAILED -> {
                            Toast.makeText(context, "导入失败: ${result.message}", Toast.LENGTH_SHORT).show()
                        }
                        else -> {
                            Toast.makeText(context, "导入失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
        } catch (e: Exception) {
            Toast.makeText(context, "读取文件失败: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
