package com.canteen.menu

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
 * 【稳定性约定 —— 绝不抛出异常】
 *  1. Android 12+ 调 setAlarmClock 需要精确闹钟权限；未授权时会抛 SecurityException。
 *     本类所有调度入口都完整捕获异常，并逐级降级：
 *     精确闹钟 → 普通精确闹钟 setExactAndAllowWhileIdle → 非精确 set → 放弃（下次启动再试）。
 *  2. 任何情况下都不会把异常抛给调用方，避免在 Application/Activity 启动路径上闪退。
 */
object AlarmScheduler {

    private const val ALARM_REQUEST = 3001
    private const val SHOW_REQUEST = 3002

    /** 闹钟触发的广播 PendingIntent（指向 MenuAlarmReceiver） */
    private fun receiverPendingIntent(context: Context): PendingIntent? {
        return try {
            val intent = Intent(context, MenuAlarmReceiver::class.java).apply {
                action = "com.canteen.menu.ACTION_DAILY_MENU"
            }
            PendingIntent.getBroadcast(
                context, ALARM_REQUEST, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 闹钟图标的「点开」PendingIntent（打开主界面，而非触发通知） */
    private fun showPendingIntent(context: Context): PendingIntent? {
        return try {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            PendingIntent.getActivity(
                context, SHOW_REQUEST, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Android 12+ 是否有精确闹钟权限。
     * 12 以下恒为 true；声明了 USE_EXACT_ALARM 的机型通常也返回 true。
     */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.canScheduleExactAlarms()
        } catch (e: Exception) {
            false
        }
    }

    /** 对齐下一次通知时间并设置闹钟（幂等，重复调用会覆盖旧闹钟）。永不抛异常。 */
    fun schedule(context: Context) {
        try {
            val repo = MenuRepository(context)
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val operation = receiverPendingIntent(context) ?: return

            // 通知已关闭：撤销闹钟，不再提醒
            if (!repo.isNotifyEnabled()) {
                runCatching { am.cancel(operation) }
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

            // 1) 优先：系统级精确闹钟（穿透省电/冻结，国产 ROM 首选）
            val exactOk = try {
                if (canScheduleExact(context)) {
                    val show = showPendingIntent(context)
                    if (show != null) {
                        am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), operation)
                        true
                    } else false
                } else false
            } catch (e: SecurityException) {
                false   // 未授予精确闹钟权限，降级
            } catch (e: Exception) {
                false
            }
            if (exactOk) return

            // 2) 降级：普通精确闹钟（多数机型仍可按时触发）
            val setOk = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, operation)
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, operation)
                }
                true
            } catch (e: Exception) {
                false
            }
            if (setOk) return

            // 3) 再降级：非精确闹钟（系统可能延迟，但至少不会完全不提醒）
            runCatching { am.set(AlarmManager.RTC_WAKEUP, triggerAt, operation) }
        } catch (e: Exception) {
            // 任何异常都吞掉：调度失败不能影响 App 正常启动与使用
        }
    }

    /** 撤销闹钟。永不抛异常。 */
    fun cancel(context: Context) {
        try {
            val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val operation = receiverPendingIntent(context) ?: return
            am.cancel(operation)
        } catch (e: Exception) {
            // 忽略
        }
    }
}
