package com.stupidtree.hitax.ui.eas.exam

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.stupidtree.component.data.DataState
import com.stupidtree.hita.eas.R
import com.stupidtree.hita.eas.databinding.ActivityEasExamBinding
import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.data.model.timetable.Timetable
import com.stupidtree.hitax.eas.EasRuntime
import com.stupidtree.hitax.ui.eas.EASActivity
import com.stupidtree.hitax.utils.TermNameFormatter
import com.stupidtree.style.base.BaseListAdapter
import com.stupidtree.style.widgets.PopUpCheckableList
import java.util.TimeZone

class ExamActivity : EASActivity<ExamViewModel, ActivityEasExamBinding>() {

    lateinit var listAdapter: ExamListAdapter
    private var availableTimetables: List<Timetable> = emptyList()
    private var importInProgress = false
    private var pendingCalendarSyncExams: List<ExamItem> = emptyList()

    private val calendarPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        val pending = pendingCalendarSyncExams
        pendingCalendarSyncExams = emptyList()
        if (pending.isEmpty()) return@registerForActivityResult
        if (granted.values.all { it }) {
            runCalendarSync(pending)
        } else {
            Toast.makeText(this, "未授予日历权限，考试没有写入", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setToolbarActionBack(binding.toolbar)
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_eas_exam, menu)
        val primary = getColorPrimary()
        if (menu != null) {
            for (i in 0 until menu.size()) {
                menu.getItem(i).icon?.let { drawable ->
                    val wrapped = DrawableCompat.wrap(drawable.mutate())
                    DrawableCompat.setTint(wrapped, primary)
                    menu.getItem(i).icon = wrapped
                }
            }
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_add_memo -> {
                showAddMemoDialog()
                true
            }
            R.id.action_sync_calendar -> {
                syncExamsToCalendar(viewModel.examInfoLiveData.value?.data.orEmpty())
                true
            }
            R.id.action_refresh -> {
                refresh()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun bindLiveData() {
        EasRuntime.timetable?.getTimetables()?.observe(this) { list ->
            availableTimetables = list.orEmpty()
        }
        viewModel.termsLiveData.observe(this) { data ->
            if (data.state == DataState.STATE.SUCCESS) {
                val terms = data.data.orEmpty()
                if (terms.isNotEmpty() && viewModel.selectedTermLiveData.value == null) {
                    viewModel.selectedTermLiveData.value =
                        terms.firstOrNull { it.isCurrent } ?: terms.first()
                }
            } else {
                binding.refresh.isRefreshing = false
                if (binding.examTermText.text.isNullOrBlank() || binding.examTermText.text == "-") {
                    binding.examTermText.setText(R.string.load_failed)
                }
            }
        }
        viewModel.selectedTermLiveData.observe(this) { term ->
            term?.let {
                binding.examTermText.text = getDisplayTermName(it)
            }
        }
        viewModel.selectedExamTypeLiveData.observe(this) { type ->
            type?.let {
                binding.examTypeText.text = when (it) {
                    ExamViewModel.ExamType.ALL -> getString(R.string.exam_type_all)
                    ExamViewModel.ExamType.MIDTERM -> getString(R.string.exam_type_midterm)
                    ExamViewModel.ExamType.FINAL -> getString(R.string.exam_type_final)
                }
            }
        }
        viewModel.examInfoLiveData.observe(this) { state ->
            binding.refresh.isRefreshing = false
            val exams = state.data.orEmpty()
            listAdapter.notifyItemChangedSmooth(exams)

            val hasData = exams.isNotEmpty()
            binding.btnImportAll.visibility = if (hasData) View.VISIBLE else View.GONE
            binding.examListCard.visibility = if (hasData) View.VISIBLE else View.GONE
            binding.emptyView.visibility = if (hasData) View.GONE else View.VISIBLE

            val errorMsg = state.message?.takeIf { it.isNotBlank() }
                ?: if (state.state == DataState.STATE.NOT_LOGGED_IN ||
                    state.state == DataState.STATE.TOKEN_INVALID
                ) {
                    getString(R.string.hint_eas_login)
                } else if (state.state == DataState.STATE.FETCH_FAILED) {
                    getString(R.string.load_failed)
                } else {
                    null
                }

            if (errorMsg != null) {
                binding.examErrorText.visibility = View.VISIBLE
                binding.examErrorText.text = errorMsg
            } else {
                binding.examErrorText.visibility = View.GONE
            }
        }
    }

    override fun refresh() {
        binding.refresh.isRefreshing = true
        viewModel.startRefresh()
    }

    override fun initViewBinding(): ActivityEasExamBinding =
        ActivityEasExamBinding.inflate(layoutInflater)

    override fun getViewModelClass(): Class<ExamViewModel> = ExamViewModel::class.java

    override fun initViews() {
        super.initViews()
        listAdapter = ExamListAdapter(this, mutableListOf()).apply {
            isMemoPredicate = { exam -> viewModel.isMemo(exam) }
        }
        bindLiveData()
        binding.refresh.setColorSchemeColors(getColorPrimary())
        binding.refresh.setOnRefreshListener { refresh() }
        binding.examStructure.adapter = listAdapter
        binding.examStructure.layoutManager = LinearLayoutManager(getThis())

        binding.examTermLayout.setOnClickListener {
            viewModel.termsLiveData.value?.data?.let { terms ->
                val names = terms.map { getDisplayTermName(it) }
                if (names.isEmpty()) return@setOnClickListener
                PopUpCheckableList<TermItem>()
                    .setListData(names, terms)
                    .setTitle(getString(R.string.pick_exam_term))
                    .setOnConfirmListener(object : PopUpCheckableList.OnConfirmListener<TermItem> {
                        override fun OnConfirm(title: String?, key: TermItem) {
                            viewModel.selectedTermLiveData.value = key
                        }
                    }).show(supportFragmentManager, "exam_terms")
            }
        }
        binding.examTypeLayout.setOnClickListener {
            val names = mutableListOf(
                getString(R.string.exam_type_all),
                getString(R.string.exam_type_midterm),
                getString(R.string.exam_type_final),
            )
            val list = arrayListOf(
                ExamViewModel.ExamType.ALL,
                ExamViewModel.ExamType.MIDTERM,
                ExamViewModel.ExamType.FINAL,
            )
            PopUpCheckableList<ExamViewModel.ExamType>()
                .setListData(names, list)
                .setTitle(getString(R.string.pick_exam_type))
                .setOnConfirmListener(object :
                    PopUpCheckableList.OnConfirmListener<ExamViewModel.ExamType> {
                    override fun OnConfirm(title: String?, key: ExamViewModel.ExamType) {
                        viewModel.selectedExamTypeLiveData.value = key
                    }
                }).show(supportFragmentManager, "exam_types")
        }
        binding.btnImportAll.setOnClickListener {
            if (!importInProgress) {
                pickImportTargetAndRun()
            }
        }
        listAdapter.setOnItemClickListener(object : BaseListAdapter.OnItemClickListener<ExamItem> {
            override fun onItemClick(data: ExamItem?, card: View?, position: Int) {
                data?.let {
                    ExamDetailFragment(it).show(supportFragmentManager, "exam_detail")
                }
            }
        })
        listAdapter.setOnItemLongClickListener(object :
            BaseListAdapter.OnItemLongClickListener<ExamItem> {
            override fun onItemLongClick(data: ExamItem?, view: View?, position: Int): Boolean {
                if (data == null || !viewModel.isMemo(data)) return false
                AlertDialog.Builder(this@ExamActivity)
                    .setTitle(R.string.exam_memo_delete_title)
                    .setMessage(data.courseName ?: "")
                    .setPositiveButton(R.string.exam_memo_delete_confirm) { _, _ ->
                        viewModel.deleteMemo(data.memoId)
                    }
                    .setNegativeButton(R.string.exam_memo_add_cancel, null)
                    .show()
                return true
            }
        })
        binding.emptyView.setOnClickListener { showAddMemoDialog() }
        viewModel.selectedExamTypeLiveData.value = ExamViewModel.ExamType.ALL
    }

    private fun getDisplayTermName(term: TermItem): String =
        TermNameFormatter.shortTermName(term.termName, term.name)

    private fun pickImportTargetAndRun() {
        val exams = viewModel.examInfoLiveData.value?.data.orEmpty()
        if (exams.isEmpty()) {
            Toast.makeText(this, R.string.eas_no_exams_to_import, Toast.LENGTH_SHORT).show()
            return
        }
        val timetableService = EasRuntime.timetable
        if (timetableService == null) {
            Toast.makeText(this, R.string.eas_exam_import_failed, Toast.LENGTH_SHORT).show()
            return
        }
        val tables = availableTimetables
        if (tables.isEmpty()) {
            Toast.makeText(this, R.string.eas_no_timetable_to_import, Toast.LENGTH_SHORT).show()
            return
        }
        if (tables.size == 1) {
            importAllExams(exams, tables.first().id)
            return
        }
        val names = tables.map { it.name?.takeIf { n -> n.isNotBlank() } ?: "未命名课表" }
        PopUpCheckableList<Timetable>()
            .setListData(names, tables)
            .setTitle(getString(R.string.eas_pick_import_timetable))
            .setOnConfirmListener(object : PopUpCheckableList.OnConfirmListener<Timetable> {
                override fun OnConfirm(title: String?, key: Timetable) {
                    importAllExams(exams, key.id)
                }
            }).show(supportFragmentManager, "exam_import_timetable")
    }

    private fun importAllExams(exams: List<ExamItem>, timetableId: String) {
        val timetableService = EasRuntime.timetable ?: return
        importInProgress = true
        binding.btnImportAll.isEnabled = false
        Toast.makeText(this, R.string.eas_importing_exams, Toast.LENGTH_SHORT).show()

        Thread {
            val attempt = runCatching {
                viewModel.importAllExams(exams, timetableId, timetableService)
            }
            runOnUiThread {
                importInProgress = false
                binding.btnImportAll.isEnabled = true
                val result = attempt.getOrElse {
                    Toast.makeText(this, R.string.eas_exam_import_failed, Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                when {
                    result.successCount == result.totalCount -> Toast.makeText(
                        this,
                        getString(R.string.eas_import_exams_success, result.successCount),
                        Toast.LENGTH_SHORT,
                    ).show()
                    result.successCount > 0 -> Toast.makeText(
                        this,
                        getString(R.string.eas_import_exams_partial, result.successCount, result.totalCount),
                        Toast.LENGTH_SHORT,
                    ).show()
                    result.skippedCount > 0 -> Toast.makeText(
                        this,
                        R.string.eas_all_exams_imported,
                        Toast.LENGTH_SHORT,
                    ).show()
                    else -> Toast.makeText(this, R.string.eas_exam_import_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun syncExamsToCalendar(exams: List<ExamItem>) {
        if (exams.isEmpty()) {
            Toast.makeText(this, "当前没有可同步的考试", Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = exams.mapNotNull { exam ->
            ExamSupport.parseExamDateTimeRange(exam.examDate, exam.examTime)?.let { range ->
                exam to range
            }
        }
        if (parsed.isEmpty()) {
            Toast.makeText(this, "考试时间格式无法识别，未写入日历", Toast.LENGTH_LONG).show()
            return
        }
        val permissions = arrayOf(
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.WRITE_CALENDAR,
        )
        if (permissions.all {
                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }
        ) {
            runCalendarSync(exams)
        } else {
            pendingCalendarSyncExams = exams
            calendarPermissionLauncher.launch(permissions)
        }
    }

    private fun runCalendarSync(exams: List<ExamItem>) {
        Thread {
            val message = runCatching {
                val calendarId = writableCalendarId()
                    ?: return@runCatching "本机没有可写日历账户，请先在系统日历里添加账户"
                var inserted = 0
                var updated = 0
                var skipped = 0
                val resolver = contentResolver
                val existing = existingCalendarExams(calendarId)
                for (exam in exams) {
                    val range = ExamSupport.parseExamDateTimeRange(exam.examDate, exam.examTime)
                    if (range == null) {
                        skipped++
                        continue
                    }
                    val (start, end) = range
                    val key = "hita:exam:${exam.memoId}:${exam.courseName.orEmpty()}@$start"
                    val title = listOfNotNull(
                        exam.courseName?.takeIf { it.isNotBlank() },
                        exam.examType?.takeIf { it.isNotBlank() }?.let { "($it)" },
                    ).joinToString(" ").ifBlank { "考试" }
                    val values = ContentValues().apply {
                        put(CalendarContract.Events.CALENDAR_ID, calendarId)
                        put(CalendarContract.Events.TITLE, title)
                        put(CalendarContract.Events.EVENT_LOCATION, exam.examLocation.orEmpty())
                        put(CalendarContract.Events.DESCRIPTION, key)
                        put(CalendarContract.Events.DTSTART, start)
                        put(CalendarContract.Events.DTEND, end)
                        put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                    }
                    val existingId = existing[key]
                    if (existingId != null) {
                        resolver.update(
                            ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existingId),
                            values,
                            null,
                            null,
                        )
                        updated++
                    } else {
                        resolver.insert(CalendarContract.Events.CONTENT_URI, values)
                        inserted++
                    }
                }
                "已写入日历：新增 $inserted，更新 $updated" +
                    if (skipped > 0) "，跳过 $skipped" else ""
            }.getOrElse { error ->
                "写入日历失败：${error.message ?: error::class.java.simpleName}"
            }
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun writableCalendarId(): Long? {
        val projection = arrayOf(CalendarContract.Calendars._ID)
        contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            projection,
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ? AND " +
                "${CalendarContract.Calendars.VISIBLE} = 1",
            arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString()),
            "${CalendarContract.Calendars.IS_PRIMARY} DESC",
        )?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getLong(0)
        }
        return null
    }

    private fun existingCalendarExams(calendarId: Long): Map<String, Long> {
        val projection = arrayOf(CalendarContract.Events._ID, CalendarContract.Events.DESCRIPTION)
        val result = LinkedHashMap<String, Long>()
        contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            "${CalendarContract.Events.CALENDAR_ID} = ? AND ${CalendarContract.Events.DESCRIPTION} LIKE ?",
            arrayOf(calendarId.toString(), "hita:exam:%"),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val desc = cursor.getString(1) ?: continue
                result[desc] = cursor.getLong(0)
            }
        }
        return result
    }

    private fun showAddMemoDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_exam_memo, null)
        val titleInput = dialogView.findViewById<AppCompatEditText>(R.id.memo_title)
        val dateInput = dialogView.findViewById<AppCompatEditText>(R.id.memo_date)
        val timeInput = dialogView.findViewById<AppCompatEditText>(R.id.memo_time)
        val locationInput = dialogView.findViewById<AppCompatEditText>(R.id.memo_location)
        val typeInput = dialogView.findViewById<AppCompatEditText>(R.id.memo_type)

        val defaultType = when (viewModel.selectedExamTypeLiveData.value) {
            ExamViewModel.ExamType.MIDTERM -> getString(R.string.exam_type_midterm)
            ExamViewModel.ExamType.FINAL -> getString(R.string.exam_type_final)
            else -> ""
        }
        if (defaultType.isNotBlank()) {
            typeInput.setText(defaultType)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.exam_memo_add_title)
            .setView(dialogView)
            .setPositiveButton(R.string.exam_memo_add_confirm, null)
            .setNegativeButton(R.string.exam_memo_add_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = titleInput.text?.toString()?.trim().orEmpty()
                if (title.isBlank()) {
                    Toast.makeText(this, R.string.exam_memo_title_required, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val item = ExamItem().apply {
                    courseName = title
                    examDate = dateInput.text?.toString()?.trim().orEmpty()
                    examTime = timeInput.text?.toString()?.trim().orEmpty()
                    examLocation = locationInput.text?.toString()?.trim().orEmpty()
                    examType = typeInput.text?.toString()?.trim().orEmpty()
                    termName = viewModel.selectedTermLiveData.value?.name ?: ""
                }
                viewModel.addMemo(item)
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
