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
import androidx.lifecycle.lifecycleScope
import com.canteen.menu.databinding.ActivityMainBinding
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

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

        setupViews()
        renderWeekMenu()

        // 确保定时任务已调度（幂等）
        MenuScheduler.scheduleDailyNotification(this)

        // 通知状态自检（鸿蒙升级后权限可能被重置）
        checkNotificationHealth()
    }

    override fun onResume() {
        super.onResume()
        // 从设置/系统页返回时，重新检查通知健康状态（用户可能刚开启权限）
        checkNotificationHealth()
    }

    private fun setupViews() {
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        binding.btnBatteryGuide.setOnClickListener {
            showBatteryGuide()
        }
        binding.btnCheckUpdate.setOnClickListener {
            checkUpdate()
        }
    }

    private fun renderWeekMenu() {
        val today = LocalDate.now()
        binding.tvTodayDate.text = buildString {
            append(today.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日")))
            append(" ")
            append(WeekMenuRenderer.weekdayCn(today))
        }

        // 先按当前缓存渲染本周菜单（可能为内置/上次云端数据）
        WeekMenuRenderer.renderWeek(this, binding.weekContainer, today)

        // 再异步从云端拉取最新已发布菜单，成功后重绘，保证与网页端一致
        lifecycleScope.launch {
            WeekMenuRenderer.refreshWeekFromCloud(
                this@MainActivity,
                binding.weekContainer,
                today
            ) { /* 拉取失败时保留当前缓存展示，不打扰用户 */ }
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

    /**
     * 通知健康自检：检查通知权限、通知渠道是否被禁用。
     * 华为/鸿蒙系统大版本升级后，常会把通知权限重置为关闭、或降级通知渠道，
     * 导致旧版本正常、升级后收不到通知。此处主动检测并引导修复。
     */
    private fun checkNotificationHealth() {
        // 1) 通知权限（Android 13+）
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }

        // 2) 通知渠道是否被禁用（Android 8.0+）
        if (BatteryHelper.isNotificationChannelDisabled(this)) {
            showChannelDisabledDialog()
            return
        }
    }

    /** 通知渠道被系统禁用时的引导 */
    private fun showChannelDisabledDialog() {
        AlertDialog.Builder(this)
            .setTitle("通知渠道已关闭")
            .setMessage(
                "检测到「每日菜单通知」渠道已被系统关闭（可能是系统升级导致）。\n\n" +
                    "请点击下方按钮，在系统通知设置中重新开启本应用的通知。"
            )
            .setPositiveButton("去开启") { _, _ ->
                openNotificationSettings()
            }
            .setNegativeButton("暂不", null)
            .show()
    }

    /** 打开应用的通知设置页 */
    private fun openNotificationSettings() {
        try {
            val intent = Intent().apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    action = android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                } else {
                    action = android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                    data = android.net.Uri.parse("package:$packageName")
                }
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "请手动在系统设置中开启通知", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBatteryGuide() {
        val isHw = BatteryHelper.isHuaweiOrHonor()
        val extraHuawei = if (isHw) {
            "\n4. 华为/鸿蒙手机：在「应用启动管理」中将本应用设为「手动管理」，并开启「允许自启动」「允许关联启动」「允许后台活动」。"
        } else {
            ""
        }
        val builder = AlertDialog.Builder(this)
            .setTitle("后台运行与省电设置")
            .setMessage(
                "为保证每个工作日能准时收到菜单通知，请完成以下设置：\n\n" +
                    "1. 关闭对本应用的电量优化；\n" +
                    "2. 在系统「应用管理」中允许本应用自启动/后台运行；\n" +
                    "3. 若使用小米/华为/OPPO/vivo 等手机，请在各自「省电管理」中将本应用加入白名单。" +
                    extraHuawei
            )
            .setPositiveButton("关闭电量优化") { _, _ ->
                BatteryHelper.requestIgnoreBatteryOptimization(this)
            }
            .setNeutralButton("打开应用设置") { _, _ ->
                if (isHw) {
                    BatteryHelper.openHuaweiAutoLaunch(this)
                } else {
                    BatteryHelper.openAppSettings(this)
                }
            }
            .setNegativeButton("取消", null)
        builder.show()
    }

    /** 检查更新：有新版本则提示并下载安装 */
    private fun checkUpdate() {
        val dialog = AlertDialog.Builder(this)
            .setTitle("检查更新")
            .setMessage("正在检查新版本…")
            .setCancelable(false)
            .create()
        dialog.show()

        AppUpdater.checkUpdate(
            this,
            onNewVersion = { info ->
                dialog.dismiss()
                AlertDialog.Builder(this)
                    .setTitle("发现新版本 ${info.versionName}")
                    .setMessage(
                        (if (info.changelog.isNotBlank()) "更新内容：\n${info.changelog}\n\n" else "") +
                            "是否立即下载并安装？下载完成后会自动弹出系统安装界面。"
                    )
                    .setPositiveButton("立即更新") { _, _ ->
                        AppUpdater.downloadAndInstall(this, info)
                    }
                    .setNegativeButton("取消", null)
                    .show()
            },
            onLatest = {
                dialog.dismiss()
                Toast.makeText(this, "当前已是最新版本", Toast.LENGTH_SHORT).show()
            },
            onError = { msg ->
                dialog.dismiss()
                Toast.makeText(this, "检查更新失败：$msg", Toast.LENGTH_LONG).show()
            }
        )
    }
}
