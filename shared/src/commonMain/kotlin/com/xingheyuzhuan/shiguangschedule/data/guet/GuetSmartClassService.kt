package com.xingheyuzhuan.shiguangschedule.data.guet

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge

/**
 * 桂电智慧课堂（classroom.guet.edu.cn）跨平台服务抽象。
 */
interface GuetSmartClassService {
    fun savedUsername(): String = ""
    fun today(): String
    fun shiftDate(date: String, deltaDays: Int): String

    suspend fun loadMyCourses(date: String): GuetSmartClassListResult
    suspend fun loadAllCourses(date: String): GuetSmartClassListResult
    suspend fun loadCourseDetail(courseId: String, subId: String): GuetSmartClassDetailResult
    suspend fun loadAsr(subId: String): GuetSmartClassAsrResult
    suspend fun loadPpt(courseId: String, subId: String): GuetSmartClassPptResult
    suspend fun loadImage(url: String): ImageBitmap? = null
    fun shareText(title: String, content: String): Boolean = false
    fun openExternalPlayer(url: String, title: String): Boolean = false
    suspend fun clearSession()

    suspend fun loginNative(
        username: String,
        password: String,
        saveAccount: Boolean
    ): GuetSmartClassListResult = GuetSmartClassListResult(message = "当前平台不支持原生登录", needAuth = true)

    suspend fun refreshAuthCaptcha(sessionId: String): GuetNativeAuthChallenge.Captcha? = null
    suspend fun submitAuthCaptcha(sessionId: String, code: String): GuetSmartClassListResult =
        GuetSmartClassListResult(message = "当前平台不支持原生验证码提交", needAuth = true)

    suspend fun sendAuthDynamicCode(sessionId: String): GuetNativeAuthChallenge.DynamicCode? = null
    suspend fun submitAuthDynamicCode(sessionId: String, code: String): GuetSmartClassListResult =
        GuetSmartClassListResult(message = "当前平台不支持动态码提交", needAuth = true)
}

object GuetSmartClassServiceRegistry {
    var service: GuetSmartClassService? = null
}

/**
 * 课堂内嵌视频播放器控制器，用于在 UI 层实现点击 AI 字幕跳转进度、切换倍速与全屏。
 */
class GuetSmartClassPlayerController {
    var onSeekRequest: ((Long) -> Unit)? = null
    var onSpeedRequest: ((Float) -> Unit)? = null

    fun seekToMs(positionMs: Long) {
        onSeekRequest?.invoke(positionMs.coerceAtLeast(0L))
    }

    fun setPlaybackSpeed(speed: Float) {
        onSpeedRequest?.invoke(speed)
    }
}

/**
 * Android 端由 Media3 ExoPlayer 注册具体实现，支持 HLS 直播与 MP4 回放、倍速、全屏与字幕跳进度。
 */
typealias GuetSmartClassPlayerSlot = @Composable (
    url: String,
    isLive: Boolean,
    title: String,
    controller: GuetSmartClassPlayerController,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier
) -> Unit

object GuetSmartClassPlayerSlotRegistry {
    var playerSlot: GuetSmartClassPlayerSlot? = null
}
