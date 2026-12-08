package com.canteen.menu

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Calendar

/**
 * 每日菜单通知的精确闹钟调度器。
 *
 * 为什么改用 AlarmManager 而不是 WorkManager：
 *  华为 / 鸿蒙（及其它国产 ROM）在 App 退到后台、被「应用启动管理」冻结后，
 *  WorkManager 的周期任务无法按时唤醒，导致到了通知时间也不触发。
 *  而 setAlarmClock 是系统级闹钟，由系统 AlarmManagerService 统一调度，
 *  能穿透省电 / 冻结限制，是国产 ROM 上定时通知最可靠的方式。
 *
 * 设计：
 *  - 每次 schedule 都「对齐到下一次通知时间」（今天未到就今天，已过就明天）；
 *  - 闹钟触发后由 MenuAlarmReceiver 发送通知，并再次 schedule 下一天（链式自续）；
 *  - 用户改时间 / 开关通知后调用 reschedule 即可立即生效。
 */
object AlarmScheduler {

    private const val ALARM_REQUEST = 3001
    private const val SHOW_REQUEST = 3002

    /** 闹钟触发的广播 PendingIntent（指向 MenuAlarmReceiver） */
    private fun receiverPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MenuAlarmReceiver::class.java).apply {
            action = "com.canteen.menu.ACTION_DAILY_MENU"
        }
        return PendingIntent.getBroadcast(
            context, ALARM_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 闹钟图标的「点开」PendingIntent（打开主界面，而非触发通知） */
    private fun showPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context, SHOW_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 对齐下一次通知时间并设置精确闹钟（幂等，重复调用会覆盖旧闹钟） */
    fun schedule(context: Context) {
        val repo = MenuRepository(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val operation = receiverPendingIntent(context)

        // 通知已关闭：撤销闹钟，不再提醒
        if (!repo.isNotifyEnabled()) {
            am.cancel(operation)
            return
        }

        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, repo.notifyHour())
            set(Calendar.MINUTE, repo.notifyMinute())
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!target.after(now)) target.add(Calendar.DAY_OF_YEAR, 1)
        val triggerAt = target.timeInMillis

        // setAlarmClock：系统级精确闹钟，无需 exact-alarm 权限，能穿透省电/冻结（国产 ROM 首选）
        val info = AlarmManager.AlarmClockInfo(triggerAt, showPendingIntent(context))
        am.setAlarmClock(info, operation)
    }

    /** 撤销闹钟 */
    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(receiverPendingIntent(context))
    }
}
