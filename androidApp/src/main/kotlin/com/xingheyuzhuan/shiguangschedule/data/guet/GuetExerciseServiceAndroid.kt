package com.xingheyuzhuan.shiguangschedule.data.guet

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.*
import com.xingheyuzhuan.shiguangschedule.GuetExerciseAuthActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.koin.core.annotation.Single
import java.time.LocalDate
import java.time.ZoneId

@Single(createdAtStart = true)
class GuetExerciseServiceAndroid(private val context: Context) : GuetExerciseService {
    private val store = GuetExerciseTokenStore(context)
    private val lock = Mutex()
    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var pending: CompletableDeferred<Boolean>? = null

    init { GuetExerciseServiceRegistry.service = this }

    override fun today() = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()
    override suspend fun detect() = withContext(Dispatchers.IO) { GuetExerciseNetProbe.detect(context) }

    override suspend fun query(channel: GuetExerciseChannel, query: ExerciseQuery) = withContext(Dispatchers.IO) {
        pending?.await()
        lock.withLock {
            try {
                val session = store.load() ?: throw ExerciseExpired()
                if (channel == GuetExerciseChannel.WEBVPN && session.cookie.isBlank()) throw ExerciseExpired()
                GuetExerciseClient(channel, session.cookie).query(store, session, query)
            } catch (_: ExerciseExpired) {
                ExerciseResult(message = "请通过学校统一身份认证授权智慧体育。", needAuth = true)
            } catch (_: java.time.format.DateTimeParseException) {
                ExerciseResult(message = "请填写有效日期，例如 2026-09-01。")
            } catch (_: Exception) {
                ExerciseResult(message = "查询失败，请检查网络或切换通道后重试。")
            }
        }
    }

    override suspend fun authorize(channel: GuetExerciseChannel, clear: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        // 回传绑定到进程而非页面，旋转屏幕后新页面也能等到同一次授权完成。
        val reply = CompletableDeferred<Boolean>()
        synchronized(this) {
            if (pending != null) return false
            pending = reply
        }
        reply.invokeOnCompletion { synchronized(this) { pending = null } }
        sessionScope.launch {
            delay(300000L)
            reply.complete(false)
        }
        val receiver = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode != Activity.RESULT_OK) {
                    reply.complete(false)
                    return
                }
                sessionScope.launch {
                    val saved = runCatching {
                        lock.withLock {
                            if (!reply.isActive) return@launch
                            if (clear) store.clear() else {
                                val bundle = requireNotNull(resultData)
                                store.save(ExerciseSession(bundle.getString("a").orEmpty(),
                                    bundle.getString("r").orEmpty(), bundle.getString("c").orEmpty()))
                            }
                        }
                    }.isSuccess
                    reply.complete(saved)
                }
            }
        }
        try {
            context.startActivity(Intent(context, GuetExerciseAuthActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("result", receiver).putExtra("channel", channel.name).putExtra("clear", clear))
        } catch (_: Exception) {
            reply.complete(false)
        }
        return reply.await()
    }
}
