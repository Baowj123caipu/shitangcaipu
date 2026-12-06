package com.canteen.menu

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate

/**
 * 通知管理器：构造并发送「当天菜单」通知。
 * 点击通知打开 MenuActivity 并携带日期参数，直达当天菜单页面。
 */
object MenuNotifier {

    private const val NOTIFICATION_ID = 1001

    fun hasPermission(context: Context): Boolean {
        return if (android.os.Build.VERSION.SDK_INT >= 33) {
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyTodayMenu(context: Context, date: LocalDate) {
        if (!hasPermission(context)) return

        val repo = MenuRepository(context)
        if (!repo.isNotifyEnabled()) return

        val menu = repo.menuFor(date)
        // 无菜单数据时不发空通知
        if (menu == null || menu.isEmpty) return

        // 点击通知 → 打开 MenuActivity，直达当天菜单
        val intent = Intent(context, MenuActivity::class.java).apply {
            putExtra(MenuActivity.EXTRA_DATE, date.format(MenuRepository.DATE_FMT))
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 正文：菜名 + 汤 + 主食
        val body = buildString {
            append(menu.dishes.joinToString("、"))
            if (menu.soup.isNotBlank()) append(" ｜ 汤：").append(menu.soup)
            if (menu.staple.isNotBlank()) append(" ｜ 主食：").append(menu.staple)
        }

        val weekday = when (date.dayOfWeek.value) {
            1 -> "周一"
            2 -> "周二"
            3 -> "周三"
            4 -> "周四"
            5 -> "周五"
            6 -> "周六"
            else -> "周日"
        }

        val notification = NotificationCompat.Builder(context, MenuApplication.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_title) + "（$weekday）")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, notification)
    }
}
