package com.canteen.menu

import android.Manifest
import android.animation.ObjectAnimator
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.animation.LinearInterpolator
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.canteen.menu.databinding.ActivityMainBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // 刷新锁：防止重复点击导致多次同步
    private var isRefreshing = false
    private var refreshAnimator: ObjectAnimator? = null

    // 前台自动同步：定期静默拉取云端菜单，管理端保存后员工端无需手动刷新即可看到最新
    private var autoSyncJob: Job? = null
    companion object {
        /** 前台自动同步间隔（毫秒）。与员工网页端 10 秒轮询对齐，取 12 秒略作错峰 */
        const val AUTO_SYNC_INTERVAL_MS = 12_000L
    }

    // 通知权限申请回调（Android 13+）
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, "未授予通知权限，将无法收到每日菜单通知", Toast.LENGTH_LONG).show()
            } else {
                // 授权后重新调度一次，确保任务在（异常兜底，避免崩溃）
                runCatching { MenuScheduler.scheduleDailyNotification(this) }
                Toast.makeText(this, "通知权限已开启", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupViews()
        renderWeekMenu()

        // 确保定时任务已调度（幂等；内部已做异常兜底，不会影响启动）
        runCatching { MenuScheduler.scheduleDailyNotification(this) }

        // 通知状态自检（鸿蒙升级后权限可能被重置）
        runCatching { checkNotificationHealth() }
    }

    override fun onResume() {
        super.onResume()
        // 从设置/系统页返回时，重新检查通知健康状态（用户可能刚开启权限）
        checkNotificationHealth()
        // 切回前台立即静默同步一次：管理端在此期间可能已发布新菜单
        lifecycleScope.launch { silentSyncMenu() }
        startAutoSync()
    }

    override fun onPause() {
        super.onPause()
        // 页面不可见时停止轮询，省电
        stopAutoSync()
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
        binding.btnRefresh.setOnClickListener {
            refreshMenu()
        }
    }

    /**
     * 前台自动同步：启动定时轮询，静默拉取云端菜单。
     * - 只在数据版本（publishedAt）变化时重绘，避免无谓刷新闪烁；
     * - 拉取失败时保留当前缓存展示，不打扰用户，下一轮继续重试（同步失败自动恢复）。
     */
    private fun startAutoSync() {
        if (autoSyncJob?.isActive == true) return
        autoSyncJob = lifecycleScope.launch {
            while (isActive) {
                delay(AUTO_SYNC_INTERVAL_MS)
                silentSyncMenu()
            }
        }
    }

    private fun stopAutoSync() {
        autoSyncJob?.cancel()
        autoSyncJob = null
    }

    /**
     * 静默同步：拉取云端最新菜单，仅当数据版本变化时才重绘。
     * 供 onResume 与定时轮询调用，全程无 Toast/无加载动画，不打扰用户。
     * 必须在协程作用域内调用。
     */
    private suspend fun silentSyncMenu() {
        if (isRefreshing) return
        try {
            val repo = MenuRepository(this@MainActivity)
            // 记住拉取前的版本；拉取后比对，变化才重绘
            val before = repo.cloudPublishedAt()
            repo.refreshFromCloud()
            val after = repo.cloudPublishedAt()
            val dataChanged = before == null || after != before
            if (dataChanged) {
                WeekMenuRenderer.renderWeek(
                    this@MainActivity,
                    binding.weekContainer,
                    WeekMenuRenderer.resolveAnchor(this@MainActivity)
                )
            }
        } catch (e: Exception) {
            // 静默失败：保留缓存内容，等待下一轮自动重试（同步失败自动恢复）
        }
    }

    /**
     * 手动刷新菜单：重新从云端（网页端数据源）拉取当前已发布菜单并更新展示。
     * - 加锁：刷新期间禁用按钮 + 图标旋转，避免重复点击导致多次同步；
     * - 加载状态：图标持续旋转，提示「正在刷新…」；
     * - 失败提示：明确 Toast 错误原因，并恢复按钮可操作状态；
     * - 无论成功失败，finally 中都恢复按钮与图标状态。
     */
    private fun refreshMenu() {
        if (isRefreshing) return
        isRefreshing = true
        setRefreshUiState(true)
        Toast.makeText(this, "正在刷新菜单…", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            try {
                val repo = MenuRepository(this@MainActivity)
                repo.refreshFromCloud()   // 拉取最新云端菜单并写入缓存
                // 用云端权威锚点重绘（与员工网页端展示同一周）
                WeekMenuRenderer.renderWeek(
                    this@MainActivity,
                    binding.weekContainer,
                    WeekMenuRenderer.resolveAnchor(this@MainActivity)
                )
                Toast.makeText(this@MainActivity, "菜单已更新（与网页端同步）", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "刷新失败：${e.message ?: "网络错误"}，请检查网络后重试",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isRefreshing = false
                setRefreshUiState(false)
            }
        }
    }

    /** 设置刷新按钮的加载状态：旋转动画 + 禁用点击 */
    private fun setRefreshUiState(loading: Boolean) {
        val btn: ImageButton = binding.btnRefresh
        btn.isEnabled = !loading
        btn.alpha = if (loading) 0.5f else 1.0f
        if (loading) {
            refreshAnimator = ObjectAnimator.ofFloat(btn, "rotation", 0f, 360f).apply {
                duration = 1000L
                repeatCount = ObjectAnimator.INFINITE
                interpolator = LinearInterpolator()
                start()
            }
        } else {
            refreshAnimator?.cancel()
            refreshAnimator = null
            btn.rotation = 0f
        }
    }

    private fun renderWeekMenu() {
        val today = LocalDate.now()
        binding.tvTodayDate.text = buildString {
            append(today.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日")))
            append(" ")
            append(WeekMenuRenderer.weekdayCn(today))
        }

        // 先按当前缓存与云端锚点渲染（可能为内置/上次云端数据）
        WeekMenuRenderer.renderCurrentWeek(this, binding.weekContainer)

        // 再异步从云端拉取最新已发布菜单，成功后按云端锚点重绘，保证与网页端一致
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
                            "是否立即下载？下载完成后会提示你进行安装。"
                    )
                    .setPositiveButton("立即更新") { _, _ ->
                        showDownloadProgress(info)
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

    /**
     * 显示下载进度对话框，实时反馈进度，下载完成后弹出「安装」提示。
     * 支持取消下载；处理下载失败、网络中断、安装异常等场景。
     */
    private fun showDownloadProgress(info: AppUpdater.UpdateInfo) {
        val progressView = layoutInflater.inflate(R.layout.dialog_update_progress, null)
        val tvStatus = progressView.findViewById<TextView>(R.id.tvUpdateStatus)
        val progressBar = progressView.findViewById<ProgressBar>(R.id.progressBar)
        val tvPercent = progressView.findViewById<TextView>(R.id.tvUpdatePercent)

        val dialog = AlertDialog.Builder(this)
            .setView(progressView)
            .setCancelable(false)
            .setNegativeButton("取消下载", null)
            .create()

        // 下载阶段不可通过返回键/点击外部关闭
        dialog.setCanceledOnTouchOutside(false)

        // 下载中状态（记录当前百分比，用于判断是否已开始）
        var lastPercent = -1

        dialog.show()

        // 绑定「取消下载」按钮
        val cancelBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        cancelBtn?.setOnClickListener {
            AppUpdater.cancelDownload(this)
            dialog.dismiss()
            Toast.makeText(this, "已取消下载", Toast.LENGTH_SHORT).show()
        }

        AppUpdater.downloadApk(
            this,
            info,
            listener = object : AppUpdater.DownloadListener {
                override fun onStart() {
                    tvStatus.text = "正在连接服务器…"
                }

                override fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long) {
                    if (percent != lastPercent) {
                        lastPercent = percent
                        progressBar.progress = percent
                        tvPercent.text = "$percent%"
                        val downloadedMb = downloadedBytes / (1024.0 * 1024.0)
                        val totalMb = totalBytes / (1024.0 * 1024.0)
                        tvStatus.text = String.format(
                            "正在下载… %.1f MB / %.1f MB",
                            downloadedMb, totalMb
                        )
                    }
                }

                override fun onComplete(apkFile: File) {
                    progressBar.progress = 100
                    tvPercent.text = "100%"
                    tvStatus.text = "下载完成"
                    dialog.dismiss()
                    // 下载完成后，弹出「安装」提示，由用户点击安装
                    promptInstall(apkFile, info)
                }

                override fun onError(message: String) {
                    dialog.dismiss()
                    if (message == "NEED_PERMISSION") {
                        // 缺少「安装未知应用」权限，引导授权
                        promptInstallPermission(info)
                    } else {
                        showDownloadError(message, info)
                    }
                }
            }
        )
    }

    /** 下载完成后提示用户安装 */
    private fun promptInstall(apkFile: File, info: AppUpdater.UpdateInfo) {
        AlertDialog.Builder(this)
            .setTitle("下载完成")
            .setMessage("新版本 ${info.versionName} 已下载完成，是否立即安装？")
            .setPositiveButton("安装") { _, _ ->
                try {
                    AppUpdater.installApk(this, apkFile)
                } catch (e: Exception) {
                    Toast.makeText(this, e.message ?: "打开安装器失败", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("稍后", null)
            .show()
    }

    /** 缺少「安装未知应用」权限时的引导 */
    private fun promptInstallPermission(info: AppUpdater.UpdateInfo) {
        AlertDialog.Builder(this)
            .setTitle("需要授权")
            .setMessage("安装新版本需要授予「安装未知应用」权限。请前往系统设置开启后，再重新点击「检查更新」。")
            .setPositiveButton("去开启") { _, _ ->
                AppUpdater.openInstallPermissionSettings(this)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    /** 下载失败提示（含重试） */
    private fun showDownloadError(message: String, info: AppUpdater.UpdateInfo) {
        AlertDialog.Builder(this)
            .setTitle("下载失败")
            .setMessage(message + "\n\n请检查网络连接后重试。")
            .setPositiveButton("重试") { _, _ ->
                showDownloadProgress(info)
            }
            .setNegativeButton("取消", null)
            .show()
    }
}
