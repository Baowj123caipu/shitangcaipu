package com.canteen.menu

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 设备重启广播接收器：重启后重新确保定时任务已调度。
 *
 * 说明：WorkManager 本身会持久化任务并在重启后自动恢复，
 * 此处再注册一次广播做兜底，确保万无一失。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            // 异常兜底：开机广播里任何失败都不能导致系统提示应用异常
            runCatching { MenuScheduler.scheduleDailyNotification(context) }
        }
    }
}
