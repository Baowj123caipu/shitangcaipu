package com.canteen.menu

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * 省电策略检测与引导
 *
 * 部分国产 ROM（小米/华为/OPPO/vivo 等）的省电策略会杀死后台进程，
 * 导致定时通知无法按时触发。本工具检测常见省电限制并引导用户放行。
 */
object BatteryHelper {

    /** 检测是否可能被省电策略限制后台运行 */
    fun isBatteryRestricted(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName).not()
    }

    /** 引导用户关闭对本应用的电量优化（白名单） */
    fun requestIgnoreBatteryOptimization(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // 部分设备不支持直接跳转，退而打开电池设置
            try {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e2: Exception) {
                // ignore
            }
        }
    }

    /** 打开应用详情页（引导用户手动开启「自启动/后台运行」） */
    fun openAppSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // ignore
        }
    }

    /** 检测是否为华为/荣耀设备（鸿蒙 HarmonyOS / EMUI / MagicOS） */
    fun isHuaweiOrHonor(): Boolean {
        val manufacturer = android.os.Build.MANUFACTURER.lowercase()
        val brand = android.os.Build.BRAND.lowercase()
        return manufacturer.contains("huawei") ||
            manufacturer.contains("honor") ||
            brand.contains("huawei") ||
            brand.contains("honor") ||
            brand.contains("harmony")
    }

    /**
     * 打开华为「应用启动管理」设置页。
     * 华为各 ROM 的启动管理 Activity 不同且多为非公开接口，鸿蒙 NEXT 无标准自启动设置入口，
     * 因此统一退化为打开应用详情页，由用户手动开启「自启动 / 允许后台活动」。
     */
    fun openHuaweiAutoLaunch(context: Context) {
        try {
            openAppSettings(context)
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (e2: Exception) {
                // ignore
            }
        }
    }

    /** 检测通知渠道是否被用户手动降级/关闭 */
    fun isNotificationChannelDisabled(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val channel = nm.getNotificationChannel(MenuApplication.CHANNEL_ID) ?: return false
        return channel.importance == android.app.NotificationManager.IMPORTANCE_NONE
    }
}
