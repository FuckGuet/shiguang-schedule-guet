package com.xingheyuzhuan.shiguangschedule.data.guet

/**
 * GUET 专版：原生账号同步与本科教务只读查询服务。
 *
 * 由平台层（Android）实现并注册到 [GuetAccountServiceRegistry]；桌面端无实现时界面会提示不可用。
 */
interface GuetAccountService {

    /** 当前平台是否提供原生实现。 */
    val available: Boolean

    /** 保存凭据（Keystore 加密）→ 原生登录 → 发现学期 → 拉取课表 → 导入到"当前课表"。 */
    suspend fun signInAndImport(username: String, password: String): GuetSyncResult

    /** 用已保存的凭据/会话立即同步一次。 */
    suspend fun syncNow(): GuetSyncResult

    /** 只返回学号用于界面回填，不向界面暴露已保存密码。 */
    fun savedUsername(): String?

    /** 用户主动请求的只读教务查询，不改动本地课表或校方记录。 */
    suspend fun queryAcademic(feature: GuetAcademicFeature, semesterId: String? = null, page: Int = 1): GuetAcademicResult

    /** 原生加载空教室筛选项（校区、教学楼、教室类型）。 */
    suspend fun loadClassroomOptions(): GuetClassroomOptionsResult =
        GuetClassroomOptionsResult(false, "当前平台不支持原生空教室查询")

    /** 原生按校区获取教学楼列表。 */
    suspend fun loadClassroomBuildings(campusId: String): List<GuetBuildingOption> = emptyList()

    /** 原生查询空闲教室列表。 */
    suspend fun queryFreeClassrooms(request: GuetClassroomQueryRequest): GuetClassroomQueryResult =
        GuetClassroomQueryResult(false, "当前平台不支持原生空教室查询")

    /** 最近一次同步结果的可读描述。 */
    fun statusText(): String

    // ---- 作息时间来源 ----
    /** "standard"=2025 官方标准模板（默认，优先为准）；"derived"=从教务数据推导。 */
    fun slotMode(): String

    fun setSlotMode(mode: String)

    // ---- GUET 专项日志（排查日志）----
    fun isGuetLogEnabled(): Boolean
    fun setGuetLogEnabled(enabled: Boolean)
    fun guetLogStatus(): String
    fun setGuetLogDirectory(path: String?)

    /** 清除已保存的凭据（不影响已导入课表）。 */
    fun signOut()

    /** 启动一次教务原生图形验证码会话（OCR 失败时供拾光原生弹窗展示）。 */
    suspend fun startAcademicCaptcha(): com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge.Captcha? = null

    /** 刷新教务原生图形验证码图片。 */
    suspend fun refreshAcademicCaptcha(sessionId: String): com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge.Captcha? = null

    /** 提交教务原生图形验证码，成功后会话 Cookie 自动写回供后续操作复用。 */
    suspend fun submitAcademicCaptcha(sessionId: String, code: String): GuetSyncResult =
        GuetSyncResult(false, "当前平台不支持原生验证码提交")
}

data class GuetSyncResult(
    val ok: Boolean,
    val message: String,
    val needCaptcha: Boolean = false
)

object GuetAccountServiceRegistry {
    @Volatile
    var service: GuetAccountService? = null
}
