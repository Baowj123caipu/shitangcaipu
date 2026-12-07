package com.canteen.menu

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 应用内更新：检测新版本 APK → 下载 → 请求安装。
 *
 * 更新源：从 UPDATE_URL 读取 version.json（含 versionCode、versionName、apkUrl）。
 * 用户点击「更新」后，若检测到新版本则自动下载并跳转系统安装器安装。
 */
object AppUpdater {

    // TODO: 部署时把这里改成你的更新服务器地址（见 README「应用内更新配置」）
    const val UPDATE_URL = "https://canteen-menu-91275.app.workbuddy.host/update/version.json"

    private var downloading = false

    /** 版本信息 */
    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val changelog: String
    )

    /** 当前应用版本 */
    fun currentVersionCode(context: Context): Int {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            pi.versionCode
        }
    }

    /**
     * 检查更新：网络获取 version.json，比对 versionCode。
     * 回调 onNewVersion(UpdateInfo) 有新版本；onLatest 已是最新；onError 出错。
     */
    fun checkUpdate(
        context: Context,
        onNewVersion: (UpdateInfo) -> Unit,
        onLatest: () -> Unit,
        onError: (String) -> Unit
    ) {
        GlobalScope.launch(Dispatchers.IO) {
            try {
                val json = fetchText(UPDATE_URL)
                val root = JSONObject(json)
                val info = UpdateInfo(
                    versionCode = root.optInt("versionCode", 0),
                    versionName = root.optString("versionName", ""),
                    apkUrl = root.optString("apkUrl", ""),
                    changelog = root.optString("changelog", "")
                )
                val cur = currentVersionCode(context)
                withContext(Dispatchers.Main) {
                    if (info.versionCode > cur && info.apkUrl.isNotBlank()) {
                        onNewVersion(info)
                    } else {
                        onLatest()
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError(e.message ?: "网络错误") }
            }
        }
    }

    /**
     * 下载 APK 到应用私有目录，下载完成后调用 installApk 跳转系统安装器。
     * 使用系统 DownloadManager，可后台下载、断点续传，且不依赖额外权限。
     */
    fun downloadAndInstall(context: Context, info: UpdateInfo) {
        if (downloading) return
        downloading = true

        // 先检查「安装未知来源应用」权限（Android 8.0+）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            Toast.makeText(context, "请先允许「安装未知应用」权限", Toast.LENGTH_LONG).show()
            openInstallPermissionSettings(context)
            downloading = false
            return
        }

        val destDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update")
        if (!destDir.exists()) destDir.mkdirs()
        val destFile = File(destDir, "menu-app-${info.versionCode}.apk")
        if (destFile.exists()) destFile.delete()

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(info.apkUrl)).apply {
            setTitle("食堂菜单更新")
            setDescription("正在下载新版本 ${info.versionName}")
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationUri(Uri.fromFile(destFile))
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
        }
        val downloadId = dm.enqueue(request)

        // 注册下载完成广播
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (id != downloadId) return
                downloading = false
                ctx.unregisterReceiver(this)
                if (destFile.exists() && destFile.length() > 0) {
                    installApk(ctx, destFile)
                } else {
                    Toast.makeText(ctx, "下载失败，请重试", Toast.LENGTH_LONG).show()
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        context.registerReceiver(receiver, filter)
        Toast.makeText(context, "已开始下载，完成后将自动弹出安装", Toast.LENGTH_SHORT).show()
    }

    /** 通过 FileProvider 暴露 APK 并跳转系统安装器 */
    private fun installApk(context: Context, apkFile: File) {
        try {
            val apkUri: Uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "打开安装器失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /** 打开「安装未知应用」授权页 */
    fun openInstallPermissionSettings(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            Toast.makeText(context, "请在系统设置中允许本应用安装未知应用", Toast.LENGTH_LONG).show()
        }
    }

    /** 检查是否有「安装未知应用」权限（Android 8.0+） */
    fun canInstall(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    private fun fetchText(urlStr: String): String {
        val url = URL(urlStr)
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "CanteenMenuApp-Updater")
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
