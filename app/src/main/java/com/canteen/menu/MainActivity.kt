package com.canteen.menu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.canteen.menu.databinding.ActivityMainBinding
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: MenuRepository

    // 通知权限申请回调（Android 13+）
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, "未授予通知权限，将无法收到每日菜单通知", Toast.LENGTH_LONG).show()
            } else {
                // 授权后重新调度一次，确保任务在
                MenuScheduler.scheduleDailyNotification(this)
                Toast.makeText(this, "通知权限已开启", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repo = MenuRepository(this)

        setupViews()
        requestNotificationPermissionIfNeeded()
        renderTodayMenu()

        // 确保定时任务已调度（幂等）
        MenuScheduler.scheduleDailyNotification(this)
    }

    private fun setupViews() {
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnBatteryGuide.setOnClickListener {
            showBatteryGuide()
        }
    }

    private fun renderTodayMenu() {
        val today = LocalDate.now()
        binding.tvTodayDate.text = buildString {
            append(today.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日")))
            append(" ")
            append(weekdayCn(today))
        }

        val menu = repo.menuFor(today)
        if (menu == null || menu.isEmpty) {
            binding.tvEmpty.visibility = android.view.View.VISIBLE
            binding.tvDishes.text = ""
            binding.tvSoup.text = ""
            binding.tvStaple.text = ""
        } else {
            binding.tvEmpty.visibility = android.view.View.GONE
            binding.tvDishes.text = menu.dishes.joinToString("\n") { "· $it" }
            binding.tvSoup.text = if (menu.soup.isNotBlank()) "汤：${menu.soup}" else ""
            binding.tvStaple.text = if (menu.staple.isNotBlank()) "主食：${menu.staple}" else ""
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun showBatteryGuide() {
        val builder = AlertDialog.Builder(this)
            .setTitle("省电策略提示")
            .setMessage(
                "为保证每个工作日上午 11:00 能准时收到菜单通知，请完成以下设置：\n\n" +
                    "1. 关闭对本应用的电量优化；\n" +
                    "2. 在系统「应用管理」中允许本应用自启动/后台运行；\n" +
                    "3. 若使用小米/华为/OPPO/vivo 等手机，请在各自「省电管理」中将本应用加入白名单。"
            )
            .setPositiveButton("关闭电量优化") { _, _ ->
                BatteryHelper.requestIgnoreBatteryOptimization(this)
            }
            .setNeutralButton("打开应用设置") { _, _ ->
                BatteryHelper.openAppSettings(this)
            }
            .setNegativeButton("取消", null)
        builder.show()
    }

    private fun weekdayCn(date: LocalDate): String = when (date.dayOfWeek.value) {
        1 -> "周一"
        2 -> "周二"
        3 -> "周三"
        4 -> "周四"
        5 -> "周五"
        6 -> "周六"
        else -> "周日"
    }
}
