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
 * 课堂内嵌视频播放器控制器：
 * - 跨半屏/全屏持有同一底层播放器实例，保证切换全屏零重载无缝续播；
 * - 支持 AI 字幕同步（用于播放器内嵌 CC 字幕）、点击字幕跳进度与倍速控制。
 */
class GuetSmartClassPlayerController {
    var platformPlayer: Any? = null
    var loadedUrl: String = ""
    var currentSpeed: Float = 1.0f
    var ccEnabled: Boolean = true
    var subtitles: List<GuetSmartClassAsrSegment> = emptyList()
        private set

    var onSeekRequest: ((Long) -> Unit)? = null
    var onSpeedRequest: ((Float) -> Unit)? = null
    var onSubtitlesChanged: ((List<GuetSmartClassAsrSegment>) -> Unit)? = null
    var onRelease: (() -> Unit)? = null

    fun seekToMs(positionMs: Long) {
        onSeekRequest?.invoke(positionMs.coerceAtLeast(0L))
    }

    fun setPlaybackSpeed(speed: Float) {
        currentSpeed = speed
        onSpeedRequest?.invoke(speed)
    }

    fun updateSubtitles(segments: List<GuetSmartClassAsrSegment>) {
        subtitles = segments
        onSubtitlesChanged?.invoke(segments)
    }

    fun release() {
        onRelease?.invoke()
        onRelease = null
        platformPlayer = null
        loadedUrl = ""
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
