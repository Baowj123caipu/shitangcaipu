package com.canteen.menu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 闹钟触发的通知接收器。
 *
 * 流程：
 *  1) 收到闹钟后先续期下一天（即使本次处理失败，也不影响明天的提醒）；
 *  2) 判断当天是否为需要推送的工作日、是否已发送过（去重）；
 *  3) 尝试从云端拉取最新菜单（失败则回退缓存），发送当天菜单通知；
 *  4) 标记当天已发送。
 */
class MenuAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext

        // 先续期：立即把闹钟调到下一天，避免处理耗时/异常导致明天没有闹钟
        runCatching { AlarmScheduler.schedule(app) }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = MenuRepository(app)
                val today = LocalDate.now()
                if (!repo.isNotifyEnabled() || !repo.isNotifyWorkday(today) || repo.hasSentToday(today)) {
                    return@launch
                }
                // 发通知前拉一次云端最新菜单，保证内容与网页端一致；失败回退本地缓存
                try {
                    repo.refreshFromCloud()
                } catch (_: Exception) {
                    // 拉取失败沿用缓存，不阻断通知
                }
                MenuNotifier.notifyTodayMenu(app, today)
                repo.markSent(today)
            } catch (_: Exception) {
                // 任何异常都不允许导致进程崩溃（广播接收器崩溃会被系统判定为应用异常）
            } finally {
                runCatching { pending.finish() }
            }
        }
    }
}
