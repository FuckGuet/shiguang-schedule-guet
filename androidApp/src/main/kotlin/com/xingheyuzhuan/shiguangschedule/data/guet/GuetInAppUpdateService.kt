package com.xingheyuzhuan.shiguangschedule.data.guet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.xingheyuzhuan.shiguangschedule.MainActivity
import com.xingheyuzhuan.shiguangschedule.R
import java.io.File

/**
 * 应用内更新下载前台保活服务（dataSync）：
 * - 切屏/锁屏时在通知栏挂载静音常驻进度通知，避免国产 ROM 冻结后台网络导致下载中断；
 * - 下载完成后自动撤下前台通知，并发送「更新包已就绪，点击安装」通知。
 */
class GuetInAppUpdateService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                ensureChannel(this)
                val notification = buildProgressNotification(
                    this,
                    version = version,
                    downloaded = 0L,
                    total = -1L,
                    verifying = false
                )
                startForegroundCompat(notification)
            }
            ACTION_PROGRESS -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val downloaded = intent.getLongExtra(EXTRA_DOWNLOADED, 0L)
                val total = intent.getLongExtra(EXTRA_TOTAL, -1L)
                val verifying = intent.getBooleanExtra(EXTRA_VERIFYING, false)
                ensureChannel(this)
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(
                    NOTIFICATION_ID_PROGRESS,
                    buildProgressNotification(this, version, downloaded, total, verifying)
                )
            }
            ACTION_COMPLETE -> {
                val version = intent.getStringExtra(EXTRA_VERSION).orEmpty()
                val apkPath = intent.getStringExtra(EXTRA_APK_PATH).orEmpty()
                stopForegroundCompat()
                if (apkPath.isNotBlank()) {
                    showReadyNotification(this, version, File(apkPath))
                }
                stopSelf()
            }
            ACTION_STOP -> {
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID_PROGRESS, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        private const val CHANNEL_ID = "guet_in_app_update"
        private const val NOTIFICATION_ID_PROGRESS = 202659
        private const val NOTIFICATION_ID_READY = 202660

        private const val ACTION_START = "com.guet.shiguangschedule.action.UPDATE_START"
        private const val ACTION_PROGRESS = "com.guet.shiguangschedule.action.UPDATE_PROGRESS"
        private const val ACTION_COMPLETE = "com.guet.shiguangschedule.action.UPDATE_COMPLETE"
        private const val ACTION_STOP = "com.guet.shiguangschedule.action.UPDATE_STOP"

        private const val EXTRA_VERSION = "version"
        private const val EXTRA_DOWNLOADED = "downloaded"
        private const val EXTRA_TOTAL = "total"
        private const val EXTRA_VERIFYING = "verifying"
        private const val EXTRA_APK_PATH = "apk_path"

        fun start(context: Context, version: String) {
            runCatching {
                val intent = Intent(context, GuetInAppUpdateService::class.java).apply {
                    action = ACTION_START
                    putExtra(EXTRA_VERSION, version)
                }
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun updateProgress(context: Context, version: String, downloaded: Long, total: Long, verifying: Boolean = false) {
            runCatching {
                ensureChannel(context)
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(
                    NOTIFICATION_ID_PROGRESS,
                    buildProgressNotification(context, version, downloaded, total, verifying)
                )
            }
        }

        fun complete(context: Context, version: String, apkFile: File) {
            runCatching {
                val intent = Intent(context, GuetInAppUpdateService::class.java).apply {
                    action = ACTION_COMPLETE
                    putExtra(EXTRA_VERSION, version)
                    putExtra(EXTRA_APK_PATH, apkFile.absolutePath)
                }
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            runCatching {
                val intent = Intent(context, GuetInAppUpdateService::class.java).apply {
                    action = ACTION_STOP
                }
                context.startService(intent)
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "应用内更新下载",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply {
                        description = "后台下载拾光课程表安装包时保持连接不断开"
                        setShowBadge(false)
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildProgressNotification(
            context: Context,
            version: String,
            downloaded: Long,
            total: Long,
            verifying: Boolean
        ): Notification {
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                0,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
            val contentText = when {
                verifying -> "正在校验安装包 SHA-256 完整性…"
                total > 0L -> "已下载 ${formatMb(downloaded)} / ${formatMb(total)} MB ($pct%)"
                downloaded > 0L -> "已下载 ${formatMb(downloaded)} MB"
                else -> "正在连接服务器…"
            }
            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("正在更新拾光课程表 $version")
                .setContentText(contentText)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setSilent(true)
                .setContentIntent(pending)
                .setProgress(100, pct, verifying || total <= 0L)
                .build()
        }

        private fun showReadyNotification(context: Context, version: String, apkFile: File) {
            if (!apkFile.isFile) return
            runCatching {
                ensureChannel(context)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val pending = PendingIntent.getActivity(
                    context,
                    1,
                    installIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle("拾光课程表 $version 下载完成")
                    .setContentText("已通过 SHA-256 校验，点击立即安装")
                    .setAutoCancel(true)
                    .setContentIntent(pending)
                    .build()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID_READY, notification)
            }
        }

        private fun formatMb(bytes: Long): String {
            val mb = bytes / (1024.0 * 1024.0)
            val tenths = (mb * 10).toInt()
            return "${tenths / 10}.${tenths % 10}"
        }
    }
}
