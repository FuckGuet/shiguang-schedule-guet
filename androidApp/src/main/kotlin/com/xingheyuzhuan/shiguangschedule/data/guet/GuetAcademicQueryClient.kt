package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import org.koin.core.annotation.Single
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI

/** 查询只使用当前登录用户的同源 Cookie/JWT；不提交评教、选退课或学籍修改。 */
@Single
class GuetAcademicQueryClient {
    private data class HttpResult(val code: Int, val body: String, val finalUri: URI)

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
        requestedSemesterId: String? = null
    ): GuetAcademicResult = withContext(Dispatchers.IO) {
        try {
            val base = academicOrigin(host)
            val studentId = resolveStudentId(base, cookie, username)
            when (feature) {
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
                    val page = get(base, path, cookie)
                    val ids = GuetAcademicParser.examTypeIds(page)
                    val entries = if (ids.isEmpty()) GuetAcademicParser.exams(page) else {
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
                    val raw = get(
                        base,
                        "student/for-std/lesson-search/semester/$semesterId/search/$studentId?queryPage__=1,120",
                        cookie
                    )
                    val (entries, total) = GuetAcademicParser.allSchoolCourses(raw)
                    GuetLog.write("ACADEMIC", "${feature.title}查询完成，展示=${entries.size}/总计=$total")
                    val msg = when {
                        entries.isEmpty() -> "查询成功，该学期暂无公开开课记录"
                        total > entries.size -> "已加载前 ${entries.size} 条（共 $total 条，可用上方搜索框过滤）"
                        else -> "已查询 $total 条开课记录"
                    }
                    GuetAcademicResult(feature, true, msg, entries, semesters)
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
            requestWithUri(base, "GET", "course-selection-api/api/v1/student/course-select/multiple-students", cookie, authToken = rawToken)
        }.getOrNull()
        if (first != null && first.code == 200) return first.body
        if (first?.code == 401) {
            val exchanged = exchangeToken(base, cookie, rawToken) ?: return null
            val second = runCatching {
                requestWithUri(base, "GET", "course-selection-api/api/v1/student/course-select/multiple-students", cookie, authToken = exchanged)
            }.getOrNull()
            if (second != null && second.code == 200) return second.body
        }
        return null
    }

    private fun exchangeToken(base: URI, cookie: String, rawToken: String): String? {
        val payload = """{"token":"${rawToken.replace("\"", "")}"}"""
        val resp = runCatching {
            requestWithUri(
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

    private fun academicOrigin(host: String): URI {
        val base = URI(host)
        require(base.scheme == "https" && base.host in ALLOWED_HOSTS && base.port == -1 &&
            base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null &&
            (base.rawPath.isNullOrEmpty() || base.rawPath == "/")) { "教务来源不在允许范围" }
        return URI("https://${base.host}/")
    }

    private fun get(base: URI, path: String, cookie: String): String = getWithUri(base, path, cookie).body

    private fun getWithUri(base: URI, path: String, cookie: String): HttpResult {
        val res = requestWithUri(base, "GET", path, cookie)
        check(res.code == 200) { "教务返回 HTTP ${res.code}" }
        return res
    }

    private fun requestWithUri(
        base: URI,
        method: String,
        path: String,
        cookie: String,
        authToken: String? = null,
        jsonBody: String? = null
    ): HttpResult {
        require(cookie.isNotBlank()) { "会话已过期，请重新登录" }
        var uri = base.resolve(path)
        var currentMethod = method
        var currentBody = jsonBody
        repeat(4) { attempt ->
            require(uri.scheme == "https" && uri.host == base.host && uri.port == base.port &&
                uri.rawUserInfo == null) {
                "请求或跳转离开当前教务主机，已停止（不外发会话）"
            }
            val conn = uri.toURL().openConnection() as HttpURLConnection
            try {
                conn.requestMethod = currentMethod
                conn.connectTimeout = 12_000
                conn.readTimeout = 20_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Cookie", cookie)
                conn.setRequestProperty("Accept", "application/json, text/html, */*")
                if (!authToken.isNullOrBlank()) {
                    conn.setRequestProperty("Authorization", authToken)
                }
                currentBody?.let { payload ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val safePath = uri.path.replace(Regex("/[0-9]+(?=/|$)"), "/{id}")
                GuetLog.write("ACADEMIC", "$currentMethod $safePath HTTP=$code")
                if (code in 300..399) {
                    check(attempt < 3) { "教务跳转次数过多" }
                    val location = conn.getHeaderField("Location") ?: error("重定向缺少地址")
                    val next = uri.resolve(location)
                    check(!Regex("authserver|/ldap/login|/sso/login").containsMatchIn(next.path)) { "会话已过期，请重新登录" }
                    if (code != 307 && code != 308) {
                        currentMethod = "GET"
                        currentBody = null
                    }
                    uri = next
                } else {
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val body = stream?.use { s ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = s.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= MAX_RESPONSE_BYTES) { "响应过大，已停止解析" }
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    }.orEmpty()
                    if (code == 200) {
                        check(!Regex("pwdEncryptSalt|<title>[^<]*统一身份认证", RegexOption.IGNORE_CASE).containsMatchIn(body)) {
                            "会话已过期，请重新登录"
                        }
                    }
                    return HttpResult(code, body, uri)
                }
            } finally {
                conn.disconnect()
            }
        }
        error("教务跳转次数过多")
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        val ALLOWED_HOSTS = setOf("bkjwtest.guet.edu.cn", "bkjw.guet.edu.cn")
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    }
}
