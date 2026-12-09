package com.stupidtree.hita.desktop.homework

import com.stupidtree.hita.desktop.api.DesktopAgendaItem
import com.stupidtree.hita.desktop.api.DesktopAgendaStatus
import com.stupidtree.hita.desktop.homework.geniusta.GeniusTaCourse
import com.stupidtree.hita.desktop.homework.model.CourseDocDetail
import com.stupidtree.hita.desktop.homework.model.CourseDocNavigation
import com.stupidtree.hita.desktop.homework.model.CourseDocSearchHit
import com.stupidtree.hita.desktop.homework.model.HomeworkErrorCode
import com.stupidtree.hita.desktop.homework.model.HomeworkItem
import com.stupidtree.hita.desktop.homework.model.HomeworkPlatform
import com.stupidtree.hita.desktop.homework.model.HomeworkSubmissionStatus
import com.stupidtree.hita.desktop.homework.model.SubmissionReceipt
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

sealed class AttachmentDownloadState {
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long?) : AttachmentDownloadState()
    data class Saved(val savedPath: String) : AttachmentDownloadState()
    data class Failed(val message: String) : AttachmentDownloadState()
}

data class SubmitErrorInfo(
    val assignmentKey: String,
    val code: HomeworkErrorCode,
    val message: String,
    val requiresReauth: Boolean,
)

data class HomeworkUiState(
    val graderConnected: Boolean = false,
    val graderAccountName: String? = null,
    val graderSyncing: Boolean = false,
    val graderLastSyncMillis: Long? = null,
    val graderError: String? = null,
    val geniusTaConnected: Boolean = false,
    val geniusTaAccountName: String? = null,
    val geniusTaSyncing: Boolean = false,
    val geniusTaLastSyncMillis: Long? = null,
    val geniusTaError: String? = null,
    val items: List<HomeworkItem> = emptyList(),
    val geniusTaCourses: List<GeniusTaCourse> = emptyList(),
    val courseDocNavs: Map<String, CourseDocNavigation> = emptyMap(),
    val courseDocNavLoading: Set<String> = emptySet(),
    val courseDocNavErrors: Map<String, String> = emptyMap(),
    val courseDocDetails: Map<String, CourseDocDetail> = emptyMap(),
    val courseDocDetailLoading: Set<String> = emptySet(),
    val courseDocDetailErrors: Map<String, String> = emptyMap(),
    val courseDocSearchResults: Map<String, List<CourseDocSearchHit>> = emptyMap(),
    val courseDocSearching: Boolean = false,
    val courseDocSearchError: String? = null,
    val downloadStates: Map<String, AttachmentDownloadState> = emptyMap(),
    val submittingAssignmentKey: String? = null,
    val lastReceipt: SubmissionReceipt? = null,
    val submitError: SubmitErrorInfo? = null,
    val bannerMessage: String? = null,
) {
    fun unfinishedCount(): Int = items.count { it.published && !it.submitted }

    fun pendingUpcomingCount(nowMillis: Long = System.currentTimeMillis()): Int =
        items.count { it.published && it.isPendingUpcoming(nowMillis) }

    fun overdueUnsubmittedCount(nowMillis: Long = System.currentTimeMillis()): Int =
        items.count { it.published && it.isOverdueUnsubmitted(nowMillis) }

    fun lateSubmittedCount(): Int = items.count { it.published && it.isLateSubmitted() }

    fun onTimeSubmittedCount(): Int = items.count { it.published && it.submitted && !it.isLateSubmitted() }

    fun agendaCandidateCount(nowMillis: Long = System.currentTimeMillis()): Int =
        items.count { it.published && it.isPendingUpcoming(nowMillis) && it.dueAtMillis != null }
}

/**
 * 管理内存作业列表合并、状态快照原子更新与「今日日程」DDL 投影的内部状态协调器。
 */
internal class HomeworkStateCoordinator(
    private val onAgendaChanged: () -> Unit,
) {
    private val stateLock = Any()
    private val stateRef = AtomicReference(HomeworkUiState())
    private val listeners = CopyOnWriteArrayList<(HomeworkUiState) -> Unit>()

    val graderItems = AtomicReference<List<HomeworkItem>>(emptyList())
    val geniusTaItems = AtomicReference<List<HomeworkItem>>(emptyList())

    fun currentState(): HomeworkUiState = stateRef.get()

    fun addStateListener(listener: (HomeworkUiState) -> Unit): AutoCloseable {
        listeners += listener
        listener(stateRef.get())
        return AutoCloseable { listeners.remove(listener) }
    }

    fun updateState(transform: (HomeworkUiState) -> HomeworkUiState) {
        val next = synchronized(stateLock) {
            val updated = transform(stateRef.get())
            stateRef.set(updated)
            updated
        }
        for (listener in listeners) {
            runCatching { listener(next) }
        }
    }

    fun setDownloadState(key: String, status: AttachmentDownloadState) {
        updateState { state ->
            state.copy(downloadStates = state.downloadStates + (key to status))
        }
    }

    fun mergedItems(): List<HomeworkItem> {
        val combined = graderItems.get() + geniusTaItems.get()
        return combined.sortedWith(
            compareBy<HomeworkItem> { it.submitted }
                .thenBy { it.dueAtMillis ?: Long.MAX_VALUE }
                .thenBy { it.courseTitle }
                .thenBy { it.title },
        )
    }

    fun markItemSubmittedLocally(item: HomeworkItem, receipt: SubmissionReceipt) {
        val targetRef = when (item.platform) {
            HomeworkPlatform.GRADER -> graderItems
            HomeworkPlatform.GENIUSTA -> geniusTaItems
        }
        val updated = targetRef.get().map { existing ->
            if (existing.id == item.id) {
                val isLate = existing.dueAtMillis != null && receipt.submittedAtMillis > existing.dueAtMillis
                existing.copy(
                    submitted = true,
                    submissionStatus = if (isLate) {
                        HomeworkSubmissionStatus.LATE_SUBMITTED
                    } else {
                        HomeworkSubmissionStatus.SUBMITTED
                    },
                    submissionId = receipt.submissionId,
                    submittedAtMillis = receipt.submittedAtMillis,
                )
            } else {
                existing
            }
        }
        targetRef.set(updated)
    }

    fun agendaItems(nowMillis: Long): List<DesktopAgendaItem> = stateRef.get().items
        .asSequence()
        .filter { it.published && it.isPendingUpcoming(nowMillis) && it.dueAtMillis != null }
        .map { item ->
            val dueMillis = item.dueAtMillis!!
            DesktopAgendaItem(
                id = "homework.${item.platform.wireName}.${item.id}",
                title = item.title,
                subtitle = "${item.courseTitle} · ${item.submissionStatus.label}",
                dueMillis = dueMillis,
                sourceLabel = item.platform.displayName,
                status = DesktopAgendaStatus.PENDING,
                actionUrl = item.webUrl,
            )
        }
        .sortedWith(compareBy<DesktopAgendaItem> { it.dueMillis }.thenBy { it.id })
        .toList()

    fun notifyAgendaSafely(isShutdown: () -> Boolean) {
        if (!isShutdown()) {
            runCatching { onAgendaChanged() }
        }
    }

    fun resetAll() {
        graderItems.set(emptyList())
        geniusTaItems.set(emptyList())
        updateState { HomeworkUiState() }
        listeners.clear()
    }
}
