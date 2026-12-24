package com.xingheyuzhuan.shiguangschedule.data.guet

import com.xingheyuzhuan.shiguangschedule.data.guet.GuetAcademicHttp.academicOrigin
import com.xingheyuzhuan.shiguangschedule.data.guet.GuetAcademicHttp.request
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.koin.core.annotation.Single
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 查询只使用当前登录用户的同源 Cookie/JWT；不提交评教、选退课或学籍修改。 */
@Single
class GuetAcademicQueryClient {
    /** 校验现有同源 WebView 会话是否属于当前登录学号。 */
    suspend fun matchesStudent(host: String, cookie: String, username: String): Boolean = withContext(Dispatchers.IO) {
        if (cookie.isBlank() || username.isBlank()) return@withContext false
        try {
            val base = academicOrigin(host)
            resolveStudentId(base, cookie, username).isNotBlank()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun query(
        feature: GuetAcademicFeature,
        host: String,
        cookie: String,
        username: String,
        requestedSemesterId: String? = null,
        page: Int = 1
    ): GuetAcademicResult = withContext(Dispatchers.IO) {
        try {
            val base = academicOrigin(host)
            val studentId = resolveStudentId(base, cookie, username)
            when (feature) {
                GuetAcademicFeature.LAB_SCHEDULE -> logAndWrap(feature, fetchLabSchedule(base, cookie))
                GuetAcademicFeature.GRADES -> {
                    val entries = GuetAcademicParser.grades(
                        get(base, "student/for-std/grade/sheet/info/$studentId", cookie)
                    )
                    logAndWrap(feature, entries)
                }
                GuetAcademicFeature.TRAINING_PLAN -> {
                    val entries = GuetAcademicParser.trainingPlan(
                        get(base, "student/for-std/program/root-module-json/$studentId?showReferenceCourse=1", cookie)
                    )
                    logAndWrap(feature, entries)
                }
                GuetAcademicFeature.SELECTED_COURSES -> {
                    val html = get(base, "student/for-std/course-table", cookie)
                    val semesters = GuetAcademicParser.semesters(html)
                    if (requestedSemesterId == null && semesters.isNotEmpty()) {
                        return@withContext GuetAcademicResult(feature, true, "请选择要查询的学期", semesters = semesters)
                    }
                    val semesterId = requestedSemesterId?.also { id ->
                        if (semesters.isNotEmpty()) {
                            require(semesters.any { it.id == id }) { "所选学期不在当前教务页面列表中，请重新获取学期" }
                        }
                    } ?: GuetAcademicParser.currentSemesterId(html)
                    val entries = GuetAcademicParser.selectedCourses(
                        get(base, GuetAcademicParser.selectedCoursePath(html, semesterId, studentId), cookie)
                    )
                    logAndWrap(feature, entries, semesters)
                }
                GuetAcademicFeature.EXAMS -> {
                    val path = "student/for-std/exam-arrange"
                    val examPage = get(base, path, cookie)
                    val ids = GuetAcademicParser.examTypeIds(examPage)
                    val entries = if (ids.isEmpty()) GuetAcademicParser.exams(examPage) else {
                        ids.flatMap { GuetAcademicParser.exams(get(base, "$path/info/$it", cookie)) }.distinct()
                    }
                    logAndWrap(feature, entries)
                }
                GuetAcademicFeature.ALL_SCHOOL_COURSES -> {
                    val html = get(base, "student/for-std/lesson-search", cookie)
                    val semesters = GuetAcademicParser.semesters(html)
                    if (requestedSemesterId == null && semesters.isNotEmpty()) {
                        return@withContext GuetAcademicResult(feature, true, "请选择要查询的开课学期", semesters = semesters)
                    }
                    val semesterId = requestedSemesterId?.also { id ->
                        if (semesters.isNotEmpty()) {
                            require(semesters.any { it.id == id }) { "所选学期不在开课查询列表中，请重新获取" }
                        }
                    } ?: GuetAcademicParser.currentSemesterId(html)
                    val currentPage = page.coerceAtLeast(1)
                    val raw = get(
                        base,
                        "student/for-std/lesson-search/semester/$semesterId/search/$studentId?queryPage__=$currentPage,120",
                        cookie
                    )
                    val (entries, total) = GuetAcademicParser.allSchoolCourses(raw)
                    GuetLog.write("ACADEMIC", "${feature.title}查询完成，展示=${entries.size}/总计=$total")
                    val msg = if (total == 0) "查询成功，该学期暂无公开开课记录" else "共 $total 条开课记录，搜索仅过滤已加载内容"
                    GuetAcademicResult(
                        feature, true, msg, entries, semesters,
                        page = currentPage, hasMore = currentPage * 120L < total, totalCount = total
                    )
                }
                GuetAcademicFeature.STUDENT_PROFILE -> {
                    val entries = fetchStudentProfile(base, cookie, username)
                    logAndWrap(feature, entries)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = GuetAcademicErrors.message(e)
            GuetLog.write("ACADEMIC", "${feature.title}失败：$message")
            GuetAcademicResult(feature, false, "${feature.title}失败：$message")
        }
    }

    private fun logAndWrap(
        feature: GuetAcademicFeature,
        entries: List<GuetAcademicEntry>,
        semesters: List<GuetAcademicSemester> = emptyList()
    ): GuetAcademicResult {
        GuetLog.write("ACADEMIC", "${feature.title}查询完成，记录数=${entries.size}")
        val msg = if (entries.isEmpty()) "查询成功，系统暂无公布记录" else "已查询 ${entries.size} 条记录"
        return GuetAcademicResult(feature, true, msg, entries, semesters)
    }

    /**
     * 三级 studentId 解析（严格匹配当前登录学号）：
     * 1) student-info HTML 的 studentsList
     * 2) student-info 重定向路径 /info/{id}（同时校验页面含当前学号）
     * 3) course-select 提取 SSO JWT → multiple-students（遇 401 自动尝试 token-check 换票）
     */
    private fun resolveStudentId(base: URI, cookie: String, username: String): String {
        val infoResp = getWithUri(base, "student/for-std/student-info", cookie)
        runCatching { return GuetAcademicParser.studentId(infoResp.body, username) }
        GuetAcademicParser.studentIdFromRedirect(infoResp.finalUri.path, infoResp.body, username)?.let { return it }
        val apiRaw = fetchMultipleStudentsRaw(base, cookie)
        if (apiRaw != null) {
            GuetAcademicParser.studentIdFromMultipleStudents(apiRaw, username)?.let { return it }
        }
        error("学生信息页中没有匹配当前学号的 studentId")
    }

    private fun fetchStudentProfile(base: URI, cookie: String, username: String): List<GuetAcademicEntry> {
        val apiRaw = fetchMultipleStudentsRaw(base, cookie)
        if (apiRaw != null) {
            runCatching { GuetAcademicParser.studentProfileFromApi(apiRaw, username) }
                .getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val infoHtml = get(base, "student/for-std/student-info", cookie)
        return GuetAcademicParser.studentProfileFromHtml(infoHtml, username)
    }

    private fun fetchMultipleStudentsRaw(base: URI, cookie: String): String? {
        val csHtml = runCatching { get(base, "student/for-std/course-select", cookie) }.getOrNull() ?: return null
        val rawToken = GuetAcademicParser.ssoToken(csHtml) ?: return null
        val first = runCatching {
            request(base, "GET", "course-selection-api/api/v1/student/course-select/multiple-students", cookie, extraHeaders = mapOf("Authorization" to rawToken))
        }.getOrNull()
        if (first != null && first.code == 200) return first.body
        if (first?.code == 401) {
            val exchanged = exchangeToken(base, cookie, rawToken) ?: return null
            val second = runCatching {
                request(base, "GET", "course-selection-api/api/v1/student/course-select/multiple-students", cookie, extraHeaders = mapOf("Authorization" to exchanged))
            }.getOrNull()
            if (second != null && second.code == 200) return second.body
        }
        return null
    }

    private fun exchangeToken(base: URI, cookie: String, rawToken: String): String? {
        val payload = """{"token":"${rawToken.replace("\"", "")}"}"""
        val resp = runCatching {
            request(
                base = base,
                method = "POST",
                path = "course-selection-api/evaluation/token-check",
                cookie = cookie,
                jsonBody = payload
            )
        }.getOrNull() ?: return null
        if (resp.code != 200) return null
        return runCatching {
            val root = json.parseToJsonElement(resp.body) as? JsonObject ?: return null
            val result = (root["result"] as? JsonPrimitive)?.intOrNull
            if (result != 0) return null
            val data = root["data"] as? JsonObject ?: return null
            (data["token"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun fetchLabSchedule(base: URI, cookie: String): List<GuetAcademicEntry> {
        // 只读取跳转头，不访问 Location 指向的地址。
        val ticket = request(
            base, "GET", "student/for-std/extra-system/newcapec-experiment/course/stu", cookie,
            followRedirects = false
        )
        val eduToken = Regex("token=([^&]+)").find(ticket.location.orEmpty())
            ?.groupValues?.get(1)?.takeIf { it.isNotBlank() } ?: error(LAB_TOKEN_ERROR)
        val path = "guet-lab-system/api/authentication/getAccessTokenByEduToken?token=" +
            URLEncoder.encode(eduToken, "UTF-8")
        val root = json.parseToJsonElement(get(base, path, cookie)) as? JsonObject
        val result = root?.get("result") as? JsonObject
        val accessToken = (result?.get("token") as? JsonPrimitive)?.takeIf { it.isString }
            ?.contentOrNull?.takeIf { it.isNotBlank() } ?: error(LAB_TOKEN_ERROR)

        val zone = TimeZone.getTimeZone("GMT+8")
        val calendar = Calendar.getInstance(zone)
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
        calendar.add(Calendar.DAY_OF_YEAR, -240)
        val start = format.format(calendar.time)
        calendar.add(Calendar.DAY_OF_YEAR, 480)
        val end = format.format(calendar.time)
        val response = request(
            base, "GET",
            "guet-lab-system/schedule/mesCourseScheduleItem/queryScheduleInfo?type=6&startDate=$start&endDate=$end",
            cookie, extraHeaders = mapOf("X-Access-Token" to accessToken)
        )
        check(response.code == 200) { "教务返回 HTTP ${response.code}" }
        return GuetAcademicParser.labSchedule(response.body)
    }

    private fun get(base: URI, path: String, cookie: String): String = getWithUri(base, path, cookie).body

    private fun getWithUri(base: URI, path: String, cookie: String): GuetAcademicHttp.HttpResp {
        val res = request(base, "GET", path, cookie)
        check(res.code == 200) { "教务返回 HTTP ${res.code}" }
        return res
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        const val LAB_TOKEN_ERROR = "未获取到实验系统令牌，请确认账号已开通实验教学系统"
    }
}
