package com.xingheyuzhuan.shiguangschedule.data.guet

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * GUET 专版：自动同步任务调度。
 *
 * - [schedule] 在 App 启动时登记周期任务（默认 6 小时 + 需要网络）；
 * - 任务只有在用户**至少成功导入过一次** GUET 课表（即存在已登记的同步目标）后才会真正工作；
 * - [runNow] 供调试/手动触发使用。
 */
object GuetSyncScheduler {

    private const val TAG = "GuetSyncScheduler"
    private const val WORK_NAME = "GuetAutoSyncWorker_Periodic"
    private const val WORK_NAME_ONCE = "GuetAutoSyncWorker_Once"
    private const val INTERVAL_HOURS = 6L

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<GuetAutoSyncWorker>(INTERVAL_HOURS, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
        Log.d(TAG, "已登记 GUET 课表自动同步周期任务（每 ${INTERVAL_HOURS} 小时）")
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        Log.d(TAG, "已取消 GUET 课表自动同步任务")
    }

    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<GuetAutoSyncWorker>().build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            WORK_NAME_ONCE,
            ExistingWorkPolicy.REPLACE,
            request
        )
        Log.d(TAG, "已手动触发一次 GUET 课表同步")
    }
}
