package com.xingheyuzhuan.shiguangschedule.data.guet

import com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge

/**
 * 桂电智慧课堂（classroom.guet.edu.cn，TENANT_ID = 21）领域模型。
 * 明确排除教室点播/电视墙与本地重型离线转写，聚焦课程浏览、多机位播放、平台 AI 字幕与课件 PPT。
 */
enum class GuetSmartClassState(val label: String) {
    LIVE("直播中"),
    UPCOMING("未开始"),
    GENERATING("回放生成中"),
    READY("可回放"),
    ENDED("已结束")
}

enum class GuetSmartClassTab(val title: String) {
    MY_COURSES("我的课程"),
    ALL_TODAY("全校今日"),
    HISTORY("历史回放")
}

data class GuetSmartClassQuantum(
    val id: String,
    val name: String,
    val timeRange: String
)

data class GuetSmartClassCourse(
    val courseId: String,
    val subId: String,
    val title: String,
    val subTitle: String = "",
    val teacher: String = "",
    val college: String = "",
    val room: String = "",
    val date: String = "",
    val quantum: String = "",
    val quantumTime: String = "",
    val subStatus: String = "",
    val state: GuetSmartClassState = GuetSmartClassState.ENDED,
    val statusLabel: String = state.label,
    val replayReady: Boolean = false
)

data class GuetSmartClassCamera(
    val key: String,
    val label: String,
    val url: String,
    val source: String = "",
    val isHls: Boolean = url.contains(".m3u8", ignoreCase = true),
    val available: Boolean? = null,
    val probeStatus: Int? = null
)

data class GuetSmartClassAsrSegment(
    val beginSec: Int,
    val endSec: Int,
    val text: String,
    val transText: String = ""
)

data class GuetSmartClassPptSlide(
    val id: String,
    val index: Int,
    val thumbUrl: String,
    val imageUrl: String,
    val createdMs: Long = 0L
)

data class GuetSmartClassListResult(
    val ok: Boolean = false,
    val date: String = "",
    val courses: List<GuetSmartClassCourse> = emptyList(),
    val message: String = "",
    val needAuth: Boolean = false,
    val authChallenge: GuetNativeAuthChallenge? = null
)

data class GuetSmartClassDetailResult(
    val ok: Boolean = false,
    val cameras: List<GuetSmartClassCamera> = emptyList(),
    val state: GuetSmartClassState = GuetSmartClassState.ENDED,
    val statusLabel: String = "",
    val message: String = "",
    val needAuth: Boolean = false,
    val authChallenge: GuetNativeAuthChallenge? = null
)

data class GuetSmartClassAsrResult(
    val ok: Boolean = false,
    val segments: List<GuetSmartClassAsrSegment> = emptyList(),
    val message: String = "",
    val needAuth: Boolean = false,
    val authChallenge: GuetNativeAuthChallenge? = null
)

data class GuetSmartClassPptResult(
    val ok: Boolean = false,
    val slides: List<GuetSmartClassPptSlide> = emptyList(),
    val message: String = "",
    val needAuth: Boolean = false,
    val authChallenge: GuetNativeAuthChallenge? = null
)
