package com.canteen.menu

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * 定时通知调度器
 *
 * 设计要点：
 * 1. 使用 WorkManager 的 PeriodicWorkRequest，最小重复周期为 15 分钟；
 *    为保证「用户设定的通知时间」准确触发，采用「每 15 分钟唤醒一次，仅在目标时间窗口真正发通知」的策略。
 * 2. 通知时间完全由用户配置（MenuRepository 中的 notifyHour/notifyMinute），
 *    本调度器不再写死任何固定时间，首次触发通过对齐用户设定时间点实现。
 * 3. WorkManager 天然支持设备重启后恢复调度；BootReceiver 兜底 ensure。
 * 4. 用户修改时间后调用 rescheduleDailyNotification 以新时间重新对齐。
 */
object MenuScheduler {

    private const val WORK_NAME = "daily_menu_notification"

    /** 按用户当前设定的通知时间调度（幂等） */
    fun scheduleDailyNotification(context: Context) {
        val repo = MenuRepository(context)
        if (!repo.isNotifyEnabled()) return

        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, repo.notifyHour())
            set(Calendar.MINUTE, repo.notifyMinute())
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!target.after(now)) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        val initialDelayMs = target.timeInMillis - now.timeInMillis

        val request = PeriodicWorkRequestBuilder<MenuNotifyWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()

        // KEEP 策略：已存在同名任务则不重复创建，避免叠加
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /**
     * 用户修改通知时间后调用：先取消旧任务，再按新时间重新调度。
     * 使用 REPLACE 策略确保新 initialDelay 立即生效，而不是沿用旧的 15 分钟周期首触发。
     */
    fun rescheduleDailyNotification(context: Context) {
        val repo = MenuRepository(context)
        if (!repo.isNotifyEnabled()) {
            cancel(context)
            return
        }

        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, repo.notifyHour())
            set(Calendar.MINUTE, repo.notifyMinute())
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!target.after(now)) {
            target.add(Calendar.DAY_OF_YEAR, 1)
        }
        val initialDelayMs = target.timeInMillis - now.timeInMillis

        val request = PeriodicWorkRequestBuilder<MenuNotifyWorker>(15, TimeUnit.MINUTES)
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
