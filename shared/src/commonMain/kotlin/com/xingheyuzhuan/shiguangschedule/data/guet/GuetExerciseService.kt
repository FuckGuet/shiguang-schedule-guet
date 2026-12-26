package com.xingheyuzhuan.shiguangschedule.data.guet

interface GuetExerciseService {
    suspend fun pickFace(): String = "当前平台不支持选图"
    suspend fun clearFaces(): Boolean = false
    suspend fun submitFace(channel: GuetExerciseChannel, draftId: String): String = "当前平台不支持上传"
    fun savedUsername(): String = ""
    suspend fun loginNative(
        channel: GuetExerciseChannel,
        username: String,
        password: String,
        saveAccount: Boolean
    ): ExerciseResult = ExerciseResult(message = "当前平台不支持原生登录", needAuth = true)
    suspend fun refreshAuthCaptcha(sessionId: String): com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge.Captcha? = null
    suspend fun submitAuthCaptcha(channel: GuetExerciseChannel, sessionId: String, code: String): ExerciseResult =
        ExerciseResult(message = "当前平台不支持原生验证码提交", needAuth = true)
    suspend fun sendAuthDynamicCode(sessionId: String): com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge.DynamicCode? = null
    suspend fun submitAuthDynamicCode(channel: GuetExerciseChannel, sessionId: String, code: String): ExerciseResult =
        ExerciseResult(message = "当前平台不支持动态码提交", needAuth = true)
    fun today(): String
    suspend fun detect(): GuetExerciseChannel
    suspend fun query(channel: GuetExerciseChannel, query: ExerciseQuery): ExerciseResult
    suspend fun authorize(channel: GuetExerciseChannel, clear: Boolean = false): Boolean
}

object GuetExerciseServiceRegistry {
    var service: GuetExerciseService? = null
}
