package com.canteen.menu

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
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
 * 应用内更新：检测新版本 APK → 下载（带进度）→ 请求安装。
 *
 * 更新源：从 UPDATE_URL 读取 version.json（含 versionCode、versionName、apkUrl）。
 * 用户点击「更新」后，若检测到新版本则显示下载进度对话框，实时反馈进度，
 * 下载完成后弹出「安装」提示，由用户点击安装。
 *
 * 进度回调接口说明：
 *  - onStart()            下载开始
 *  - onProgress(percent, downloadedBytes, totalBytes)  实时进度（主线程）
 *  - onComplete(file)     下载完成，返回本地 APK 文件
 *  - onError(message)     下载失败（含原因分析）
 */
object AppUpdater {

    // 更新源：Gitee 码云 raw 直链（国内移动网络直连稳定）
    const val UPDATE_URL = "https://gitee.com/bao-wenjie-123/shitangcaipu/raw/master/version.json"

    /** 版本信息 */
    data class UpdateInfo(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val changelog: String
    )

    /**
     * 下载进度回调（全部在主线程调用）
     */
    interface DownloadListener {
        fun onStart()
        fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long)
        fun onComplete(apkFile: File)
        fun onError(message: String)
    }

    private var downloading = false

    /** 记录当前下载任务，用于取消 */
    private var currentDownloadId: Long = -1L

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
     * 下载 APK，通过 DownloadListener 回调实时进度。
     * 使用系统 DownloadManager，支持断点续传、后台下载，并在应用内实时展示进度。
     *
     * @param context  上下文（通常为 Activity，用于注册广播）
     * @param info     更新信息（含 apkUrl）
     * @param listener 进度回调（主线程）
     * @param onCancel 用户点击取消时的回调（可选）
     */
    fun downloadApk(
        context: Context,
        info: UpdateInfo,
        listener: DownloadListener,
        onCancel: (() -> Unit)? = null
    ) {
        if (downloading) {
            listener.onError("已有下载任务进行中")
            return
        }

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

        // 检查「安装未知来源应用」权限（Android 8.0+）——提前校验，避免下载完才发现装不了
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            listener.onError("NEED_PERMISSION")
            return
        }

        // 目标文件
        val destDir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "update")
        if (!destDir.exists()) destDir.mkdirs()
        val destFile = File(destDir, "menu-app-${info.versionCode}.apk")

        // 若本地已有同名且完整的 APK，直接复用（避免重复下载）
        if (destFile.exists() && destFile.length() > 0) {
            listener.onStart()
            listener.onProgress(100, destFile.length(), destFile.length())
            listener.onComplete(destFile)
            return
        }

        val request = DownloadManager.Request(Uri.parse(info.apkUrl)).apply {
            setTitle("食堂菜单更新")
            setDescription("正在下载新版本 ${info.versionName}")
            // 下载过程中显示系统通知（用户切后台也能看到），完成后不自动消失
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationUri(Uri.fromFile(destFile))
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
        }
        val downloadId = dm.enqueue(request)
        currentDownloadId = downloadId
        downloading = true
        listener.onStart()

        // 注册下载完成广播
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (id != downloadId) return
                ctx.unregisterReceiver(this)
                downloading = false
                currentDownloadId = -1L

                val query = DownloadManager.Query().setFilterById(downloadId)
                dm.query(query).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))
                        val reason = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_REASON))
                        when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                if (destFile.exists() && destFile.length() > 0) {
                                    listener.onComplete(destFile)
                                } else {
                                    listener.onError("下载文件不完整，请重试")
                                }
                            }
                            DownloadManager.STATUS_FAILED -> {
                                listener.onError(describeDownloadFailure(reason))
                            }
                            else -> {
                                listener.onError("下载已中断（状态码 $status）")
                            }
                        }
                    } else {
                        listener.onError("下载任务未找到，可能已被系统取消")
                    }
                }
            }
        }
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        context.registerReceiver(receiver, filter)

        // 轮询下载进度（主线程 Handler，每 200ms 查一次）
        val handler = Handler(Looper.getMainLooper())
        val progressRunnable = object : Runnable {
            override fun run() {
                if (!downloading || currentDownloadId != downloadId) return
                val query = DownloadManager.Query().setFilterById(downloadId)
                dm.query(query).use { cursor ->
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))
                        if (status == DownloadManager.STATUS_RUNNING ||
                            status == DownloadManager.STATUS_PENDING ||
                            status == DownloadManager.STATUS_PAUSED
                        ) {
                            val bytes = cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                            val total = cursor.getLong(cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                            if (total > 0) {
                                val percent = ((bytes * 100) / total).toInt().coerceIn(0, 100)
                                listener.onProgress(percent, bytes, total)
                            }
                        }
                    }
                }
                handler.postDelayed(this, 200)
            }
        }
        handler.postDelayed(progressRunnable, 200)
    }

    /** 取消当前正在进行的下载 */
    fun cancelDownload(context: Context) {
        if (!downloading || currentDownloadId <= 0) return
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.remove(currentDownloadId)
        } catch (e: Exception) {
            // 忽略取消异常
        }
        downloading = false
        currentDownloadId = -1L
    }

    /** 下载失败原因 → 中文提示 */
    private fun describeDownloadFailure(reason: Int): String {
        return when (reason) {
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "存储空间不足，无法完成下载"
            DownloadManager.ERROR_DEVICE_NOT_FOUND -> "未找到存储设备"
            DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "文件已存在"
            DownloadManager.ERROR_CANNOT_RESUME -> "无法续传下载，请重试"
            DownloadManager.ERROR_FILE_ERROR -> "文件读写错误"
            DownloadManager.ERROR_HTTP_DATA_ERROR -> "网络数据传输错误"
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "下载地址重定向次数过多"
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "服务器返回错误（可能链接失效）"
            DownloadManager.ERROR_UNKNOWN -> "未知错误"
            else -> "下载失败（错误码 $reason）"
        }
    }

    /** 通过 FileProvider 暴露 APK 并跳转系统安装器 */
    fun installApk(context: Context, apkFile: File) {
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
            throw IllegalStateException("无法打开系统安装器：${e.message}")
        }
    }

    /** 打开「安装未知应用」授权页 */
    fun openInstallPermissionSettings(context: Context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        } catch (e: Exception) {
            // 兜底：无对应设置页时忽略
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
        conn.instanceFollowRedirects = true
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
