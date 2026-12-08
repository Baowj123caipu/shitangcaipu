package com.canteen.menu

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.time.LocalTime

/**
 * 定时通知 Worker：每 15 分钟唤醒一次，仅在目标时间窗口内真正发送通知。
 *
 * 逻辑：
 *  - 判断今天是否为「需要推送的工作日」（周一~周五，排除节假日，纳入调休补班）。
 *  - 判断当前时间是否已到达用户设定的通知时间（默认 11:00），
 *    且尚未超过该时间 + 30 分钟（避免一天内重复发送）。
 *  - 通过「当天已发送标记」去重，确保同一天只发一次。
 */
class MenuNotifyWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val repo = MenuRepository(applicationContext)
        if (!repo.isNotifyEnabled()) return Result.success()

        val today = LocalDate.now()
        if (!repo.isNotifyWorkday(today)) return Result.success()

        val target = LocalTime.of(repo.notifyHour(), repo.notifyMinute())
        val now = LocalTime.now()

        // 在 [目标时间, 目标时间+30分钟] 窗口内触发一次
        val windowEnd = target.plusMinutes(30)
        if (now.isBefore(target) || now.isAfter(windowEnd)) {
            return Result.success()
        }

        // 去重：当天已发送则跳过
        if (repo.hasSentToday(today)) return Result.success()

        // 尝试从云端刷新一次最新菜单，失败则回退到本地缓存（保证通知内容与网页端一致）
        try {
            repo.refreshFromCloud()
        } catch (e: Exception) {
            // 拉取失败时沿用缓存，不阻断通知
        }

        MenuNotifier.notifyTodayMenu(applicationContext, today)
        repo.markSent(today)
        return Result.success()
    }
}
