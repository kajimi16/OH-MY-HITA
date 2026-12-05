package com.stupidtree.hitax.ui.eas.exam

import android.app.Application
import androidx.lifecycle.LiveData
import androidx.lifecycle.MediatorLiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.switchMap
import com.stupidtree.component.data.DataState
import com.stupidtree.component.data.Trigger
import com.stupidtree.hita.api.TimetableService
import com.stupidtree.hitax.data.model.eas.ExamItem
import com.stupidtree.hitax.data.model.eas.TermItem
import com.stupidtree.hitax.data.repository.EASRepository
import com.stupidtree.hitax.data.source.local.ExamMemoStore
import com.stupidtree.hitax.ui.eas.EASViewModel

class ExamViewModel(application: Application) : EASViewModel(application) {
    private val easRepository = EASRepository.getInstance(application)
    private val memoStore = ExamMemoStore(application)

    private val pageController = MutableLiveData<Trigger>()

    val termsLiveData: LiveData<DataState<List<TermItem>>> = pageController.switchMap {
        easRepository.getAllTerms()
    }

    private val remoteExamsLiveData: LiveData<DataState<List<ExamItem>>> = pageController.switchMap {
        easRepository.getExamInfo()
    }

    val selectedTermLiveData: MutableLiveData<TermItem> = MutableLiveData()
    val selectedExamTypeLiveData: MutableLiveData<ExamType> = MutableLiveData(ExamType.ALL)

    /** 最近一次教务返回的考试；删备忘录时不能把它一起丢掉。 */
    private var serverExams: List<ExamItem> = emptyList()
    private var lastRemoteState: DataState<List<ExamItem>>? = null
    private var memoIds: Set<String> = emptySet()

    private val mergedExams = MediatorLiveData<DataState<List<ExamItem>>>()

    /** 合并源或任一筛选条件变化都会重算，不依赖界面手动调用刷新。 */
    val examInfoLiveData: LiveData<DataState<List<ExamItem>>> =
        MediatorLiveData<DataState<List<ExamItem>>>().apply {
            addSource(mergedExams) { publish(this) }
            addSource(selectedTermLiveData) { publish(this) }
            addSource(selectedExamTypeLiveData) { publish(this) }
        }

    init {
        mergedExams.addSource(remoteExamsLiveData) { state ->
            lastRemoteState = state
            if (state.state == DataState.STATE.SUCCESS) {
                serverExams = state.data.orEmpty()
            }
            rebuildMerged()
        }
        rebuildMerged()
    }

    private fun rebuildMerged() {
        val memos = memoStore.load()
        memoIds = memos.mapTo(HashSet()) { it.memoId }
        val merged = serverExams + memos
        val remote = lastRemoteState
        mergedExams.value = if (merged.isNotEmpty() || remote == null || remote.state == DataState.STATE.SUCCESS) {
            DataState(merged, DataState.STATE.SUCCESS).apply {
                if (remote != null && remote.state != DataState.STATE.SUCCESS) {
                    message = remote.message
                }
            }
        } else {
            DataState(emptyList<ExamItem>(), remote.state).apply {
                message = remote.message
            }
        }
    }

    private fun publish(target: MutableLiveData<DataState<List<ExamItem>>>) {
        val state = mergedExams.value ?: return
        if (state.state != DataState.STATE.SUCCESS) {
            target.value = state
            return
        }
        val data = state.data.orEmpty()
        val term = selectedTermLiveData.value
        val type = selectedExamTypeLiveData.value
        val filtered = data.filter { matchTerm(it, term) && matchType(it.examType, type) }
        target.value = DataState(filtered, DataState.STATE.SUCCESS).apply {
            message = state.message
        }
    }

    fun isMemo(item: ExamItem): Boolean = item.memoId in memoIds

    fun startRefresh() {
        pageController.value = Trigger.actioning
        rebuildMerged()
    }

    fun addMemo(item: ExamItem) {
        memoStore.add(item)
        rebuildMerged()
    }

    fun deleteMemo(memoId: String) {
        memoStore.delete(memoId)
        rebuildMerged()
    }

    fun importAllExams(
        exams: List<ExamItem>,
        timetableId: String,
        timetableService: TimetableService,
    ): ExamImportResult {
        val existing = timetableService.getEventsDuringSync(0L, Long.MAX_VALUE)
        val plan = ExamSupport.planImport(exams, timetableId, existing)
        if (plan.toInsert.isNotEmpty()) {
            timetableService.actionAddEvents(plan.toInsert)
        }
        return ExamImportResult(
            totalCount = plan.totalCount,
            successCount = plan.toInsert.size,
            skippedCount = plan.skippedCount,
        )
    }

    private fun matchTerm(item: ExamItem, term: TermItem?): Boolean {
        if (term == null) return true
        val raw = (item.termName ?: "").trim()
        if (raw.isBlank()) {
            val examDate = (item.examDate ?: "").trim()
            val year = Regex("(\\d{4})").find(examDate)?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (year != null) {
                val years = Regex("(\\d{4})").findAll(term.yearCode).mapNotNull { it.value.toIntOrNull() }.toList()
                if (years.isNotEmpty()) {
                    val min = years.minOrNull() ?: year
                    val max = years.maxOrNull() ?: year
                    return year in min..max
                }
            }
            return true
        }
        val compact = raw.replace("\\s".toRegex(), "")
        val targetName = term.name.replace("\\s".toRegex(), "")
        if (compact == targetName) return true
        val code = term.getCode().replace("\\s".toRegex(), "")
        if (compact == code) return true
        val yearName = term.yearName.replace("\\s".toRegex(), "")
        val termName = term.termName.replace("\\s".toRegex(), "")
        return (yearName.isNotBlank() && compact.contains(yearName) && compact.contains(termName))
    }

    private fun matchType(examType: String?, type: ExamType?): Boolean {
        if (type == null || type == ExamType.ALL) return true
        val raw = (examType ?: "").trim()
        if (raw.isBlank()) return true
        return when (type) {
            ExamType.MIDTERM -> raw.contains("期中")
            ExamType.FINAL -> raw.contains("期末")
            ExamType.ALL -> true
        }
    }

    data class ExamImportResult(
        val totalCount: Int,
        val successCount: Int,
        val skippedCount: Int,
    )

    enum class ExamType {
        ALL,
        MIDTERM,
        FINAL
    }
}
