package com.stupidtree.hitax.data.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.workDataOf
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.stupidtree.hitax.data.source.preference.CourseReminderStore
import java.util.concurrent.TimeUnit

/**
 * 课程提醒调度器
 */
object CourseReminderScheduler {
    private const val UNIQUE_WORK_NAME = "course_reminder"
    private const val START_WORK_TAG = "course_reminder_start"
    internal const val START_ONLY = "course_reminder_start_only"

    /**
     * 启动课程提醒（每15分钟检查一次）
     */
    fun schedule(context: Context) {
        // 15分钟是 WorkManager 的最小间隔
        val request = PeriodicWorkRequestBuilder<CourseReminderWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiresBatteryNotLow(false)
                    .build()
            )
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    /**
     * 取消课程提醒
     */
    fun cancel(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.cancelUniqueWork(UNIQUE_WORK_NAME)
        manager.cancelAllWorkByTag(START_WORK_TAG)
    }

    /**
     * 根据开关状态自动调度或取消
     */
    fun autoSchedule(context: Context) {
        val store = CourseReminderStore.getInstance(context)
        if (store.isEnabled() || store.isEndReminderEnabled()) {
            schedule(context)
            if (store.isEnabled()) {
                refreshStart(context)
            } else {
                WorkManager.getInstance(context).cancelAllWorkByTag(START_WORK_TAG)
            }
        } else {
            cancel(context)
        }
    }

    fun refreshStart(context: Context) {
        if (CourseReminderStore.getInstance(context).isEnabled()) {
            enqueueStartCheck(context, "${START_WORK_TAG}_refresh", ExistingWorkPolicy.REPLACE, 0)
        }
    }

    internal fun scheduleStartCheck(context: Context, targetTime: Long) {
        // 周期检查和上一次提醒可能发现同一个目标时间，保留单个待运行任务。
        enqueueStartCheck(
            context,
            "${START_WORK_TAG}_$targetTime",
            ExistingWorkPolicy.KEEP,
            (targetTime - System.currentTimeMillis()).coerceAtLeast(0),
        )
    }

    private fun enqueueStartCheck(
        context: Context,
        name: String,
        policy: ExistingWorkPolicy,
        delayMillis: Long,
    ) {
        val request = OneTimeWorkRequestBuilder<CourseReminderWorker>()
            .setInputData(workDataOf(START_ONLY to true))
            .addTag(START_WORK_TAG)
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(name, policy, request)
    }
}
