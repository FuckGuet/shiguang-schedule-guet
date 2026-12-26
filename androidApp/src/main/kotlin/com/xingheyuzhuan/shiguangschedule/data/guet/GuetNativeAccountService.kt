package com.xingheyuzhuan.shiguangschedule.data.guet

import android.graphics.BitmapFactory
import android.util.Log
import android.webkit.CookieManager
import androidx.compose.ui.graphics.asImageBitmap
import com.xingheyuzhuan.shiguangschedule.ui.settings.guet.GuetNativeAuthChallenge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport
import com.xingheyuzhuan.shiguangschedule.data.repository.AppSettingsRepository
import com.xingheyuzhuan.shiguangschedule.data.repository.CourseConversionRepository
import org.koin.core.annotation.Single

/**
 * GUET 专版：原生账号同步实现（Koin 单例，构造时注册到 [GuetAccountServiceRegistry]）。
 *
 * 与闭源 GUET课程表 同思路的**纯原生链路**（不经过 WebView）：
 * ```
 * 凭据(Keystore) → LDAP 登录(含验证码 OCR) → 原生解析学期 → print-data 拉课表
 *   → 导入"当前课表" → 登记自动同步目标（供周期 Worker 继续静默更新）
 * ```
 */
@Single(createdAtStart = true)
class GuetNativeAccountService(
    private val appContext: android.content.Context,
    private val credentialStore: GuetCredentialStore,
    private val casCookieStore: GuetCasCookieStore,
    private val autoLogin: GuetAutoLogin,
    private val timetableClient: GuetTimetableClient,
    private val semesterDiscovery: GuetSemesterDiscovery,
    private val academicQueryClient: GuetAcademicQueryClient,
    private val emptyClassroomClient: GuetEmptyClassroomClient,
    private val syncStore: GuetSyncStore,
    private val courseConversionRepository: CourseConversionRepository,
    private val appSettingsRepository: AppSettingsRepository
) : GuetAccountService {

    init {
        GuetLog.attach(appContext)
        GuetAccountServiceRegistry.service = this
        Log.d(TAG, "原生账号同步服务已注册（已有凭据：${credentialStore.has()}）")
    }

    override val available: Boolean = true

    override fun savedUsername(): String? = credentialStore.load()?.first

    override suspend fun queryAcademic(feature: GuetAcademicFeature, semesterId: String?, page: Int): GuetAcademicResult {
        val username = credentialStore.load()?.first
            ?: return GuetAcademicResult(feature, false, "请先保存并登录教务账号")
        // Existing timetable-import sessions are accepted only after the school's student-info
        // page identifies this same account. Never treat cookie presence as authentication.
        for (host in ACADEMIC_HOSTS) {
            val cookie = withContext(Dispatchers.Main) {
                runCatching { CookieManager.getInstance().getCookie(host) }.getOrNull().orEmpty()
            }
            if (academicQueryClient.matchesStudent(host, cookie, username)) {
                return academicQueryClient.query(feature, host, cookie, username, semesterId, page)
            }
        }
        return when (val login = autoLogin.login()) {
            is GuetAutoLogin.Outcome.Success -> {
                academicQueryClient.query(feature, login.host, login.cookieHeader, username, semesterId, page)
            }
            GuetAutoLogin.Outcome.CaptchaRequired -> GuetAcademicResult(feature, false, "请输入教务图形验证码继续查询", needCaptcha = true)
            is GuetAutoLogin.Outcome.WrongCredentials -> GuetAcademicResult(feature, false, "账号或密码不正确：${login.message}")
            is GuetAutoLogin.Outcome.Failed -> GuetAcademicResult(feature, false, "连接教务失败：${login.message}")
        }
    }

    private suspend fun resolveAcademicSession(username: String): Pair<String, String>? {
        for (host in ACADEMIC_HOSTS) {
            val cookie = withContext(Dispatchers.Main) {
                runCatching { CookieManager.getInstance().getCookie(host) }.getOrNull().orEmpty()
            }
            if (academicQueryClient.matchesStudent(host, cookie, username)) {
                return host to cookie
            }
        }
        return null
    }

    override suspend fun loadClassroomOptions(): GuetClassroomOptionsResult {
        val username = credentialStore.load()?.first
            ?: return GuetClassroomOptionsResult(false, "请先保存并登录本科教务账号")
        val existing = resolveAcademicSession(username)
        if (existing != null) {
            return emptyClassroomClient.loadOptions(existing.first, existing.second)
        }
        return when (val login = autoLogin.login()) {
            is GuetAutoLogin.Outcome.Success -> emptyClassroomClient.loadOptions(login.host, login.cookieHeader)
            GuetAutoLogin.Outcome.CaptchaRequired -> GuetClassroomOptionsResult(false, "请输入教务图形验证码继续查询", needCaptcha = true)
            is GuetAutoLogin.Outcome.WrongCredentials -> GuetClassroomOptionsResult(false, "账号或密码不正确：${login.message}")
            is GuetAutoLogin.Outcome.Failed -> GuetClassroomOptionsResult(false, "连接教务失败：${login.message}")
        }
    }

    override suspend fun loadClassroomBuildings(campusId: String): List<GuetBuildingOption> {
        val username = credentialStore.load()?.first ?: return emptyList()
        val existing = resolveAcademicSession(username)
        val session = existing ?: when (val login = autoLogin.login()) {
            is GuetAutoLogin.Outcome.Success -> login.host to login.cookieHeader
            else -> return emptyList()
        }
        return runCatching { emptyClassroomClient.loadBuildings(session.first, session.second, campusId) }
            .getOrDefault(emptyList())
    }

    override suspend fun queryFreeClassrooms(request: GuetClassroomQueryRequest): GuetClassroomQueryResult {
        val username = credentialStore.load()?.first
            ?: return GuetClassroomQueryResult(false, "请先保存并登录本科教务账号")
        val existing = resolveAcademicSession(username)
        if (existing != null) {
            return emptyClassroomClient.queryFreeRooms(existing.first, existing.second, request)
        }
        return when (val login = autoLogin.login()) {
            is GuetAutoLogin.Outcome.Success -> emptyClassroomClient.queryFreeRooms(login.host, login.cookieHeader, request)
            GuetAutoLogin.Outcome.CaptchaRequired -> GuetClassroomQueryResult(false, "请输入教务图形验证码继续查询", needCaptcha = true)
            is GuetAutoLogin.Outcome.WrongCredentials -> GuetClassroomQueryResult(false, "账号或密码不正确：${login.message}")
            is GuetAutoLogin.Outcome.Failed -> GuetClassroomQueryResult(false, "连接教务失败：${login.message}")
        }
    }

    override suspend fun signInAndImport(username: String, password: String): GuetSyncResult {
        credentialStore.save(username, password)
        return syncNow()
    }

    override suspend fun syncNow(): GuetSyncResult {
        val tableId = appSettingsRepository.getAppSettingsOnce().currentCourseTableId.ifBlank { null }
            ?: return GuetSyncResult(false, "没有可用的课表，请先在应用里创建一个课表")

        if (!credentialStore.has()) {
            return GuetSyncResult(false, "尚未保存账号，请先填写学号与密码")
        }

        GuetLog.write("SYNC", "开始同步：课表=$tableId 已有凭据=${credentialStore.has()}")
        var cookieHeader = ""
        var host = ""
        when (val login = autoLogin.login()) {
            is GuetAutoLogin.Outcome.Success -> {
                cookieHeader = login.cookieHeader
                host = login.host
            }
            GuetAutoLogin.Outcome.CaptchaRequired ->
                return GuetSyncResult(false, "请输入教务图形验证码完成同步", needCaptcha = true)
            is GuetAutoLogin.Outcome.WrongCredentials ->
                return GuetSyncResult(false, "学号或密码错误：${login.message}")
            is GuetAutoLogin.Outcome.Failed ->
                return GuetSyncResult(false, "登录失败：${login.message}")
        }

        val base = if (host.endsWith("/")) host else "$host/"
        Log.d(TAG, "登录成功（$base），开始原生发现学期")
        GuetLog.write("SYNC", "登录成功，入口=$base，Cookie 数=${cookieHeader.split(";").size}")

        val discovery = semesterDiscovery.discover(base, cookieHeader)
        val semesters = discovery.semesters
        GuetLog.write("SEMESTER", "学期候选=${semesters.size} ${semesters.take(5).map { "${it.id}:${it.label}" }}")
        GuetLog.write("SEMESTER", "课表页长度=${discovery.html.length}；显式开学日期=${semesterDiscovery.extractStartDate(discovery.html)}；第N周反推=${semesterDiscovery.deriveStartDateFromWeekText(discovery.html)}")
        if (semesters.isEmpty()) {
            return GuetSyncResult(false, "未能获取学期列表（可能是教务页面结构变化或会话无效）")
        }

        var lastError = ""
        for (semester in semesters.take(3)) {
            when (val outcome = timetableClient.fetch(base, semester.id, cookieHeader, syncStore.slotMode() == "derived")) {
                is GuetTimetableClient.Outcome.Success -> {
                    if (outcome.courses.isEmpty()) {
                        lastError = "学期「${semester.label}」没有课"
                        continue
                    }
                    return runCatching {
                        courseConversionRepository.importCourses(tableId, outcome.courses)

                        // 课程时间段（作息）：闭源版会抓，本专版补齐
                        // 作息表由客户端按官方 11 小节为基准给出（推导模式仅在偏差>10分钟时采用实测值）
                        val slots = outcome.timeSlots.ifEmpty { GuetTimetableClient.GUET_STANDARD_SLOTS }
                        GuetLog.write("SLOTS", "采用作息 " + slots.size + " 节：" + slots.joinToString(" ") { it.number.toString() + ":" + it.startTime + "-" + it.endTime })
                        if (slots.isNotEmpty()) {
                            courseConversionRepository.importTimeSlots(tableId, slots, 45, 10)
                            Log.d(TAG, "已导入作息时间段 ${slots.size} 节")
                            GuetLog.write("SLOTS", "作息时间段 ${slots.size} 节：首=" + slots.first().startTime + "-" + slots.first().endTime + " 末=" + slots.last().startTime + "-" + slots.last().endTime)
                        } else {
                            GuetLog.write("SLOTS", "作息时间段为空（comm/gethours 未取到或解析失败）")
                        }

                        // 写入学期配置（开学日期 + 总周数）——否则课表永远显示第 1 周。
                        // 与 JS 适配脚本同一套取值逻辑：先找显式日期，再按"第N周"反推。
                        val startDate = outcome.startDate
                            ?: semesterDiscovery.extractStartDate(discovery.html)
                            ?: semesterDiscovery.deriveStartDateFromWeekText(discovery.html)
                            ?: syncStore.startDate()
                        // 总周数：优先用学期起止日期算，其次用课程最大周次
                        val maxWeek = run {
                            val fromRange = runCatching {
                                if (outcome.startDate != null && outcome.endDate != null) {
                                    val days = java.time.temporal.ChronoUnit.DAYS.between(
                                        java.time.LocalDate.parse(outcome.startDate),
                                        java.time.LocalDate.parse(outcome.endDate)
                                    )
                                    Math.ceil((days + 1) / 7.0).toInt()
                                } else null
                            }.getOrNull()
                            fromRange ?: outcome.courses.flatMap { it.weeks }.maxOrNull() ?: 20
                        }
                        courseConversionRepository.importCourseConfig(
                            tableId,
                            CourseImportExport.CourseConfigJsonModel(
                                semesterStartDate = startDate,
                                semesterTotalWeeks = maxWeek.coerceIn(1, 30),
                                defaultClassDuration = 45,
                                defaultBreakDuration = 10,
                                firstDayOfWeek = 1
                            )
                        )
                        Log.d(TAG, "学年配置：start=$startDate weeks=${maxWeek.coerceIn(1, 30)}")

                        syncStore.upsert(
                            GuetSyncStore.Target(
                                tableId = tableId,
                                semesterId = semester.id,
                                baseUrl = base,
                                adapterId = "GUET",
                                adapterName = "桂林电子科技大学"
                            )
                        )
                        val msg = "已导入 ${outcome.courses.size} 条课程、${slots.size} 节作息（${semester.label}）" +
                            if (startDate != null) "，开学日期 $startDate" else "（开学日期未识别，请手动设置）"
                        syncStore.markResult(tableId, true, msg)
                        Log.d(TAG, msg)
                        GuetLog.write("SYNC", "同步结束：成功 $msg")
                        GuetSyncResult(true, msg)
                    }.getOrElse { e ->
                        GuetLog.write("SYNC", "入库异常：${e.message}")
                        GuetSyncResult(false, "入库失败：${e.message}")
                    }
                }
                GuetTimetableClient.Outcome.SessionExpired -> lastError = "会话失效"
                is GuetTimetableClient.Outcome.Failed -> lastError = outcome.message
            }
        }

        syncStore.markResult(tableId, false, lastError)
        GuetLog.write("SYNC", "同步结束：失败 " + lastError.ifBlank { "没有取到课程" })
        return GuetSyncResult(false, lastError.ifBlank { "没有取到课程" })
    }

    override fun statusText(): String = syncStore.lastResult()

    override fun slotMode(): String = syncStore.slotMode()

    override fun setSlotMode(mode: String) {
        syncStore.saveSlotMode(if (mode == "derived") "derived" else "standard")
        GuetLog.write("LOG", "作息来源切换为 " + syncStore.slotMode())
    }

    override fun isGuetLogEnabled(): Boolean = GuetLog.enabled

    override fun setGuetLogEnabled(enabled: Boolean) {
        GuetLog.enabled = enabled
        GuetLog.write("LOG", "开关切换为 $enabled；${GuetLog.statusText()}")
        if (enabled) requestLogPermissionIfNeeded()
    }

    /** 开启日志时自动呼出存储授权：Android 11+ 走"所有文件访问"设置页。 */
    private fun requestLogPermissionIfNeeded() {
        if (!GuetLog.needsAllFilesAccess()) return
        runCatching {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                android.net.Uri.parse("package:" + appContext.packageName)
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            GuetLog.write("LOG", "已呼出「所有文件访问」授权页")
        }.onFailure {
            runCatching {
                appContext.startActivity(
                    android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            GuetLog.write("LOG", "呼出授权页失败：${it.message}")
        }
    }

    override fun guetLogStatus(): String = GuetLog.statusText()

    override fun setGuetLogDirectory(path: String?) {
        if (path.isNullOrBlank()) {
            GuetLog.clearCustomDirectory()
            GuetLog.write("LOG", "恢复默认目录：${GuetLog.logDirectory().absolutePath}")
        } else {
            GuetLog.setCustomDirectory(path)
        }
    }

    override fun signOut() {
        credentialStore.clear()
        casCookieStore.clear()
        runCatching { GuetSmartClassTokenStore(appContext).clear() }
        Log.d(TAG, "已清除本地保存的账号凭据与统一认证信任票据")
    }

    override suspend fun startAcademicCaptcha(): GuetNativeAuthChallenge.Captcha? {
        val session = autoLogin.startManualCaptcha() ?: return null
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(session.imageBytes, 0, session.imageBytes.size)?.asImageBitmap()
        }.getOrNull()
        return GuetNativeAuthChallenge.Captcha(
            sessionId = session.sessionId,
            image = bitmap,
            allowWebFallback = false,
            message = "请输入教务登录图形验证码"
        )
    }

    override suspend fun refreshAcademicCaptcha(sessionId: String): GuetNativeAuthChallenge.Captcha? {
        val session = autoLogin.refreshManualCaptcha(sessionId) ?: return null
        val bitmap = runCatching {
            BitmapFactory.decodeByteArray(session.imageBytes, 0, session.imageBytes.size)?.asImageBitmap()
        }.getOrNull()
        return GuetNativeAuthChallenge.Captcha(
            sessionId = session.sessionId,
            image = bitmap,
            allowWebFallback = false,
            message = "请输入新的图形验证码"
        )
    }

    override suspend fun submitAcademicCaptcha(sessionId: String, code: String): GuetSyncResult {
        return when (val outcome = autoLogin.submitManualCaptcha(sessionId, code)) {
            is GuetAutoLogin.Outcome.Success -> GuetSyncResult(true, "验证码校验通过，正在继续…")
            GuetAutoLogin.Outcome.CaptchaRequired -> GuetSyncResult(false, "验证码不正确，请刷新重试", needCaptcha = true)
            is GuetAutoLogin.Outcome.WrongCredentials -> GuetSyncResult(false, "学号或密码错误：${outcome.message}")
            is GuetAutoLogin.Outcome.Failed -> GuetSyncResult(false, outcome.message)
        }
    }

    private companion object {
        val ACADEMIC_HOSTS = listOf("https://bkjwtest.guet.edu.cn", "https://bkjw.guet.edu.cn")
        const val TAG = "GuetNativeAccountService"
    }
}
