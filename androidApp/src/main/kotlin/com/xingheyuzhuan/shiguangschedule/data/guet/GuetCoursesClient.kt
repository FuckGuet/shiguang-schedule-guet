package com.xingheyuzhuan.shiguangschedule.data.guet

import java.net.HttpURLConnection
import java.net.URI

internal sealed interface GuetCoursesResponse<out T> {
    data class Success<T>(val data: T) : GuetCoursesResponse<T>
    data object Unauthorized : GuetCoursesResponse<Nothing>
    data class Error(val message: String) : GuetCoursesResponse<Nothing>
}

/** 畅课（courses.guet.edu.cn）只读 HTTPS 客户端；仅接收隔离进程 Cookie，不跟随跨站重定向。 */
internal object GuetCoursesClient {
    const val BASE = "https://courses.guet.edu.cn"
    private const val ALLOWED_HOST = "courses.guet.edu.cn"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private const val MY_COURSES_BODY =
        """{"fields":"id,name,course_code,start_date,end_date,is_started,is_closed,academic_year_id,semester_id,credit,display_name,instructors(id,name),course_attributes(teaching_class_name)","page":1,"page_size":50,"conditions":{"classify_type":"recently_started","keyword":""}}"""

    fun request(
        method: String,
        path: String,
        cookie: String,
        jsonBody: String? = null
    ): GuetCoursesResponse<String> {
        if (cookie.isBlank()) return GuetCoursesResponse.Unauthorized
        val uri = runCatching { URI("$BASE$path") }.getOrNull()
            ?: return GuetCoursesResponse.Error("请求路径无效")
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !uri.host.equals(ALLOWED_HOST, ignoreCase = true)
        ) {
            return GuetCoursesResponse.Error("非畅课官方域名请求已拦截")
        }

        return runCatching {
            val conn = (uri.toURL().openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                requestMethod = method
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Cookie", cookie)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("X-Requested-With", "XMLHttpRequest")
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            try {
                if (jsonBody != null) {
                    conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308, 401, 403)) {
                    return@runCatching GuetCoursesResponse.Unauthorized
                }
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    return@runCatching GuetCoursesResponse.Error("服务返回 HTTP $code")
                }
                val trimmed = body.trimStart()
                if (trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
                    trimmed.startsWith("<html", ignoreCase = true)
                ) {
                    return@runCatching GuetCoursesResponse.Unauthorized
                }
                GuetCoursesResponse.Success(body)
            } finally {
                conn.disconnect()
            }
        }.getOrElse { error ->
            GuetCoursesResponse.Error("网络请求失败：${error.message ?: error.javaClass.simpleName}")
        }
    }

    fun fetchTodos(cookie: String): GuetCoursesResponse<List<GuetCourseTodo>> =
        when (val res = request("GET", "/api/todos?no-intercept=true", cookie)) {
            is GuetCoursesResponse.Success -> runCatching {
                GuetCoursesResponse.Success(GuetCoursesParser.parseTodos(res.data))
            }.getOrElse { GuetCoursesResponse.Error("待办数据解析失败") }
            is GuetCoursesResponse.Unauthorized -> GuetCoursesResponse.Unauthorized
            is GuetCoursesResponse.Error -> res
        }

    fun fetchMyCourses(cookie: String): GuetCoursesResponse<List<GuetCourseItem>> =
        when (val res = request("POST", "/api/my-courses", cookie, MY_COURSES_BODY)) {
            is GuetCoursesResponse.Success -> runCatching {
                GuetCoursesResponse.Success(GuetCoursesParser.parseCourses(res.data))
            }.getOrElse { GuetCoursesResponse.Error("课程列表解析失败") }
            is GuetCoursesResponse.Unauthorized -> GuetCoursesResponse.Unauthorized
            is GuetCoursesResponse.Error -> res
        }

    fun fetchRadarRollcalls(cookie: String): GuetCoursesResponse<List<GuetCourseRollcall>> =
        when (val res = request("GET", "/api/radar/rollcalls?api_version=1.1.0", cookie)) {
            is GuetCoursesResponse.Success -> runCatching {
                GuetCoursesResponse.Success(GuetCoursesParser.parseRollcalls(res.data))
            }.getOrElse { GuetCoursesResponse.Error("点名雷达解析失败") }
            is GuetCoursesResponse.Unauthorized -> GuetCoursesResponse.Unauthorized
            is GuetCoursesResponse.Error -> res
        }

    fun fetchRecentCourses(cookie: String): GuetCoursesResponse<List<GuetRecentCourse>> =
        when (val res = request("GET", "/api/user/recently-visited-courses", cookie)) {
            is GuetCoursesResponse.Success -> runCatching {
                GuetCoursesResponse.Success(GuetCoursesParser.parseRecentCourses(res.data))
            }.getOrElse { GuetCoursesResponse.Error("最近访问课程解析失败") }
            is GuetCoursesResponse.Unauthorized -> GuetCoursesResponse.Unauthorized
            is GuetCoursesResponse.Error -> res
        }

    fun fetchLatestBulletins(cookie: String): GuetCoursesResponse<List<GuetCourseDynamicItem>> {
        val courseBulletins = request("GET", "/api/bulletins/latest", cookie)
        if (courseBulletins is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val orgBulletins = request("GET", "/api/org-bulletin/bulletins/latest", cookie)
        if (orgBulletins is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val alerts = request("GET", "/api/alert/messages", cookie)
        if (alerts is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val errors = listOf(courseBulletins, orgBulletins, alerts).filterIsInstance<GuetCoursesResponse.Error>()
        if (errors.size == 3) return errors.first()
        val items = buildList {
            (courseBulletins as? GuetCoursesResponse.Success)?.data?.let { raw ->
                runCatching { addAll(GuetCoursesParser.parseLatestBulletins(raw, "课程公告")) }
            }
            (orgBulletins as? GuetCoursesResponse.Success)?.data?.let { raw ->
                runCatching { addAll(GuetCoursesParser.parseLatestBulletins(raw, "学校公告")) }
            }
            (alerts as? GuetCoursesResponse.Success)?.data?.let { raw ->
                runCatching { addAll(GuetCoursesParser.parseAlertMessages(raw)) }
            }
        }
        return GuetCoursesResponse.Success(items)
    }

    fun fetchCourseDetail(cookie: String, courseId: Long): GuetCoursesResponse<GuetCourseDetail> {
        val hwRes = request("GET", "/api/courses/$courseId/homework-activities?page=1&page_size=20", cookie)
        if (hwRes is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val bulletinRes = request(
            "GET",
            "/api/courses/$courseId/bulletins?conditions=%7B%22start_date%22%3A%22%22%2C%22end_date%22%3A%22%22%2C%22keyword%22%3A%22%22%7D",
            cookie
        )
        if (bulletinRes is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val rollcallRes = request("GET", "/api/courses/$courseId/modules/rollcalls", cookie)
        if (rollcallRes is GuetCoursesResponse.Unauthorized) return GuetCoursesResponse.Unauthorized

        val homeworks = (hwRes as? GuetCoursesResponse.Success)?.data
            ?.let { runCatching { GuetCoursesParser.parseHomeworks(it) }.getOrNull() }
            .orEmpty()
        val bulletins = (bulletinRes as? GuetCoursesResponse.Success)?.data
            ?.let { runCatching { GuetCoursesParser.parseBulletins(it) }.getOrNull() }
            .orEmpty()
        val rollcalls = (rollcallRes as? GuetCoursesResponse.Success)?.data
            ?.let { runCatching { GuetCoursesParser.parseRollcalls(it) }.getOrNull() }
            .orEmpty()

        val errors = listOf(hwRes, bulletinRes, rollcallRes).filterIsInstance<GuetCoursesResponse.Error>()
        if (errors.size == 3) return errors.first()
        return GuetCoursesResponse.Success(GuetCourseDetail(homeworks, bulletins, rollcalls,
            warning = if (errors.isEmpty()) null else "部分课程信息加载失败，请重试"))
    }

    // 来源: apk-c/06-network-api.md & endpoints.json (inferred)，未验证前不接入自动刷新。
    private fun <T> read(cookie: String, path: String, parse: (String) -> T): GuetCoursesResponse<T> =
        when (val result = request("GET", path, cookie)) {
            is GuetCoursesResponse.Success -> GuetCoursesResponse.Success(parse(result.data))
            is GuetCoursesResponse.Error -> result
            GuetCoursesResponse.Unauthorized -> GuetCoursesResponse.Unauthorized
        }

    fun fetchProfile(cookie: String) = read(cookie, "/api/profile", GuetCoursesParser::parseProfile)

    fun fetchCourseTimetables(cookie: String, courseId: Long) =
        read(cookie, "/api/courses/$courseId/timetables") { GuetCoursesParser.parseTimetables(it, courseId) }

    fun fetchCourseExams(cookie: String, courseId: Long) =
        read(cookie, "/api/courses/$courseId/exams", GuetCoursesParser::parseExams)

    fun fetchCourseScores(cookie: String, courseId: Long) =
        read(cookie, "/api/courses/$courseId/student/score-item-groups", GuetCoursesParser::parseScores)
}
