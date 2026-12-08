package com.canteen.menu

import android.content.Context

/**
 * 定时通知调度器（统一入口）。
 *
 * 底层已切换为 AlarmManager 精确闹钟（见 AlarmScheduler），
 * 以解决华为 / 鸿蒙系统上 WorkManager 周期任务被冻结、到点不触发的问题。
 * 保留本类的函数名不变，调用方无需改动。
 */
object MenuScheduler {

    /** 按用户当前设定的通知时间调度（幂等） */
    fun scheduleDailyNotification(context: Context) {
        AlarmScheduler.schedule(context)
    }

    /** 用户修改通知时间后调用：按新时间重新对齐闹钟 */
    fun rescheduleDailyNotification(context: Context) {
        AlarmScheduler.schedule(context)
    }

    /** 关闭通知：撤销闹钟 */
    fun cancel(context: Context) {
        AlarmScheduler.cancel(context)
    }
}
