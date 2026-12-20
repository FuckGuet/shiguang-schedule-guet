package com.xingheyuzhuan.shiguangschedule.data.guet

/**
 * GUET 专版：原生账号同步服务（与闭源 GUET课程表 同思路——不经过 WebView 直接调用学校接口）。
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
    suspend fun queryAcademic(feature: GuetAcademicFeature, semesterId: String? = null): GuetAcademicResult

    /** 仅在用户打开空教室时准备会话，不导入课表。 */
    suspend fun prepareClassroom(): GuetSyncResult = GuetSyncResult(false, "当前平台不支持空教室页面")

    /** 最近一次同步结果的可读描述。 */
    fun statusText(): String

    // ---- 作息时间来源 ----
    /** "standard"=2025 官方标准模板（默认，优先为准）；"derived"=从教务数据推导。 */
    fun slotMode(): String

    fun setSlotMode(mode: String)

    // ---- GUET 专项日志（两条链路的排查日志）----
    /** 日志开关是否开启。 */
    fun isGuetLogEnabled(): Boolean

    /** 开关日志；开启后由界面负责申请"所有文件访问/存储"权限。 */
    fun setGuetLogEnabled(enabled: Boolean)

    /** 日志状态/路径的可读描述。 */
    fun guetLogStatus(): String

    /** 自定义日志目录（留空则恢复默认：内置存储根目录/GUETLogs）。 */
    fun setGuetLogDirectory(path: String?)

    /** 清除已保存的凭据（不影响已导入课表）。 */
    fun signOut()
}

data class GuetSyncResult(
    val ok: Boolean,
    val message: String
)

object GuetAccountServiceRegistry {
    @Volatile
    var service: GuetAccountService? = null
}
