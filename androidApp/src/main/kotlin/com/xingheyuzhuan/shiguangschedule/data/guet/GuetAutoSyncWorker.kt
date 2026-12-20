package com.xingheyuzhuan.shiguangschedule.data.guet

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.xingheyuzhuan.shiguangschedule.MainActivity
import com.xingheyuzhuan.shiguangschedule.R
import com.xingheyuzhuan.shiguangschedule.data.repository.CourseConversionRepository
import org.koin.android.annotation.KoinWorker

/**
 * GUET 专版：课表自动同步 Worker（周期任务，默认 6 小时）。
 *
 * 三级策略：
 *  1. **会话直取**：直接复用 WebView 登录后的 Cookie 拉取课表（不存密码也能用）；
 *  2. **凭据重登**：会话失效且用户已同意保存凭据时，走 [GuetAutoLogin] 的 LDAP 登录协议
 *     重新建立会话，再用新 Cookie 重试（校内入口）；
 *  3. **通知兜底**：需要验证码 / 密码失效 / 重登失败 → 发通知请用户打开 App 手动登录，
 *     绝不静默失败。
 *
 * 入库复用官方 `CourseConversionRepository.importCourses`（与页面导入同一条路径，整表覆盖）。
 */
@KoinWorker
class GuetAutoSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val store: GuetSyncStore,
    private val client: GuetTimetableClient,
    private val credentialStore: GuetCredentialStore,
    private val autoLogin: GuetAutoLogin,
    private val courseConversionRepository: CourseConversionRepository
) : CoroutineWorker(appContext, workerParams) {

    private enum class NotifyKind(val priority: Int) {
        OTHER(1),
        SESSION_EXPIRED(2),
        CAPTCHA_REQUIRED(3),
        WRONG_CREDENTIALS(4)
    }

    override suspend fun doWork(): Result {
        val targets = store.enabledTargets()
        if (targets.isEmpty()) {
            Log.d(TAG, "没有已登记的同步目标，跳过")
            return Result.success()
        }

        var notifyKind: NotifyKind? = null
        var notifyDetail = ""
        var successCount = 0

        fun recordNotify(kind: NotifyKind, detail: String) {
            if (notifyKind == null || kind.priority > notifyKind!!.priority) {
                notifyKind = kind
                notifyDetail = detail
            }
        }

        for (target in targets) {
            val semesterId = target.semesterId ?: continue
            val baseUrl = target.baseUrl ?: continue

            var outcome = client.fetch(baseUrl, semesterId)

            // 会话失效 → 尝试凭据自动重登（WebVPN 前缀需要 SSO 会话，这里不适用）
            if (outcome is GuetTimetableClient.Outcome.SessionExpired &&
                credentialStore.has() && !isWebVpnBase(baseUrl)
            ) {
                if (credentialStore.isAutoLoginPaused()) {
                    val msg = "自动重登已暂停，请重新登录更新密码"
                    recordNotify(NotifyKind.WRONG_CREDENTIALS, msg)
                    store.markResult(target.tableId, false, msg)
                    continue
                }
                Log.d(TAG, "会话失效，尝试凭据自动重登…")
                when (val login = autoLogin.login()) {
                    is GuetAutoLogin.Outcome.Success -> {
                        Log.d(TAG, "重登成功（${login.host}），重新拉取课表")
                        outcome = client.fetch(baseUrl, semesterId, login.cookieHeader)
                    }
                    GuetAutoLogin.Outcome.CaptchaRequired -> {
                        val msg = "教务要求输入验证码"
                        recordNotify(NotifyKind.CAPTCHA_REQUIRED, msg)
                        store.markResult(target.tableId, false, msg)
                        continue
                    }
                    is GuetAutoLogin.Outcome.WrongCredentials -> {
                        credentialStore.setAutoLoginPaused(true)
                        val msg = login.message.ifBlank { "保存的密码已失效" }
                        recordNotify(NotifyKind.WRONG_CREDENTIALS, msg)
                        store.markResult(target.tableId, false, msg)
                        continue
                    }
                    is GuetAutoLogin.Outcome.Failed -> {
                        recordNotify(NotifyKind.OTHER, login.message)
                        store.markResult(target.tableId, false, login.message)
                        continue
                    }
                }
            }

            when (outcome) {
                is GuetTimetableClient.Outcome.Success -> {
                    if (outcome.courses.isEmpty()) {
                        store.markResult(target.tableId, false, "学期 $semesterId 未解析到课程")
                        continue
                    }
                    runCatching {
                        courseConversionRepository.importCourses(target.tableId, outcome.courses)
                    }.onSuccess {
                        successCount++
                        val msg = "已更新 ${outcome.courses.size} 条课程"
                        store.markResult(target.tableId, true, msg)
                        Log.d(TAG, "同步成功 table=${target.tableId} courses=${outcome.courses.size}")
                    }.onFailure { e ->
                        store.markResult(target.tableId, false, "入库失败：${e.message}")
                    }
                }

                GuetTimetableClient.Outcome.SessionExpired -> {
                    val msg = "教务会话已过期"
                    recordNotify(NotifyKind.SESSION_EXPIRED, msg)
                    store.markResult(target.tableId, false, msg)
                }

                is GuetTimetableClient.Outcome.Failed -> {
                    recordNotify(NotifyKind.OTHER, outcome.message)
                    store.markResult(target.tableId, false, outcome.message)
                }
            }
        }

        when (notifyKind) {
            NotifyKind.CAPTCHA_REQUIRED -> notify(
                "GUET 课表自动同步：需要验证码",
                "教务系统要求输入验证码，自动重登已暂停。请打开 App 手动登录教务并重新导入，" +
                    "之后自动同步会继续。"
            )
            NotifyKind.WRONG_CREDENTIALS -> notify(
                "GUET 课表自动同步：密码已失效",
                "保存的教务密码无法登录（可能已改密或被要求改密）。请打开 App 重新导入并更新凭据。" +
                    "原因：$notifyDetail"
            )
            NotifyKind.SESSION_EXPIRED -> notify(
                "GUET 课表自动同步：需要重新登录",
                "教务会话已过期。请打开 App 重新登录教务并再次导入；如需免手动，可在导入时同意保存凭据。"
            )
            NotifyKind.OTHER -> if (successCount == 0) {
                Log.d(TAG, "本轮同步未成功：$notifyDetail")
            }
            null -> Log.d(TAG, "本轮同步完成，成功 $successCount 个课表")
        }

        return Result.success()
    }

    private fun isWebVpnBase(baseUrl: String): Boolean =
        baseUrl.contains("v.guet.edu.cn")

    private fun notify(title: String, content: String) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "GUET 课表自动同步",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "教务会话过期、需要验证码等自动同步状态提醒" }
            )
        }

        val contentIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID, notification) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Log.d(TAG, "已发出通知（需 POST_NOTIFICATIONS 权限）")
        }
    }

    private companion object {
        const val TAG = "GuetAutoSyncWorker"
        const val CHANNEL_ID = "guet_auto_sync"
        const val NOTIFICATION_ID = 0x6775_0001
    }
}
