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
}
