package com.canteen.menu

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

class MenuApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // 启动路径上的所有初始化都做异常隔离：
        // 任何一步失败都不能让 App 启动即闪退（v1.4.0 曾因闹钟权限抛 SecurityException 崩溃）
        runCatching { createNotificationChannel() }
        runCatching { MenuScheduler.scheduleDailyNotification(this) }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notification_channel_desc)
                // 重要：允许横幅弹出 + 声音 + 震动，鸿蒙升级后需重新确保这些属性
                enableVibration(true)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            // createNotificationChannel 是幂等的：若渠道已存在且被系统降级，
            // 需用 IMPORTANCE 重新赋值——但系统不允许应用把用户手动降级的渠道重新提级。
            // 因此这里先创建，再检查重要性，若被降级则引导用户手动开启（在 MainActivity 处理）。
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "daily_menu_channel"
        lateinit var instance: MenuApplication
            private set
    }
}
