package com.xingheyuzhuan.shiguangschedule.data.guet

enum class GuetExerciseChannel { CAMPUS_DIRECT, WEBVPN }

object GuetExerciseEndpoints {
    const val VPN_HEX = "77726476706e69737468656265737421a1a70fca777e3d083059d9fe"
    const val VPN_SELF_HEX = "77726476706e69737468656265737421e6b94689222426557a1dc7af96"
    const val DIRECT_HOST = "10.60.58.102"
    const val DIRECT_PORT = 81
    const val CAS_HOST = "cas.guet.edu.cn"
    const val WEBVPN_HOST = "v.guet.edu.cn"
    const val TENANT_ID = "547"
    const val DIRECT = "http://$DIRECT_HOST:$DIRECT_PORT"
    const val VPN = "https://$WEBVPN_HOST/http-81/$VPN_HEX"
    const val CALLBACK = "$DIRECT/#/pages/oauth/callback"
    fun base(channel: GuetExerciseChannel) = if (channel == GuetExerciseChannel.WEBVPN) VPN else DIRECT

    fun decideChannel(isCellularWithoutVpn: Boolean, tcpReachable: Boolean) =
        if (!isCellularWithoutVpn && tcpReachable) GuetExerciseChannel.CAMPUS_DIRECT else GuetExerciseChannel.WEBVPN
}

enum class ExerciseSection(val title: String) {
    POINTS("实时查询"), RUN("历史记录"), SCORE("体测成绩"), FACE("人脸采集")
}

data class ExerciseQuery(
    val section: ExerciseSection,
    val page: Int = 1,
    val passed: Boolean? = null,
    val date: String = ""
)

data class ExerciseRow(val title: String, val detail: String)
data class ExerciseRunSummary(
    val semesterName: String, val completedDistance: String, val targetDistance: String, val passCount: String
)

data class ExerciseRunRecord(
    val semesterName: String, val start: String, val end: String, val distance: String,
    val duration: String, val speed: String, val validDistance: String, val passed: Boolean?
)

class ExerciseFace(val school: androidx.compose.ui.graphics.ImageBitmap?,
    val draft: androidx.compose.ui.graphics.ImageBitmap?, val existing: Boolean, val draftId: String?)

data class ExerciseResult(
    val rows: List<ExerciseRow> = emptyList(),
    val message: String = "",
    val more: Boolean = false,
    val needAuth: Boolean = false,
    val summary: ExerciseRunSummary? = null,
    val records: List<ExerciseRunRecord> = emptyList(),
    val face: ExerciseFace? = null,
    val authChallenge: com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge? = null
)
