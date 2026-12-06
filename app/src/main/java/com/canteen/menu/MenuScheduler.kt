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
 *    为保证「每天 11:00 触发」，采用「每 15 分钟唤醒一次，仅在目标时间点真正发通知」的策略，
 *    这样即便系统延迟，也能在 11:00 后 15 分钟内补发，且满足系统对后台任务的最低间隔限制。
 * 2. WorkManager 天然支持设备重启后恢复调度（持久化在系统数据库中），无需额外处理；
 *    但为稳妥起见，仍注册 BootReceiver 在重启后主动 ensure 一次。
 * 3. 首次调度通过 initialDelay 对齐到下一个 11:00 附近。
 */
object MenuScheduler {

    private const val WORK_NAME = "daily_menu_notification"

    fun scheduleDailyNotification(context: Context) {
        // 计算到下一个「11:00 附近」的初始延迟，让首次触发尽早对齐目标时间
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 11)
            set(Calendar.MINUTE, 0)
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

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
