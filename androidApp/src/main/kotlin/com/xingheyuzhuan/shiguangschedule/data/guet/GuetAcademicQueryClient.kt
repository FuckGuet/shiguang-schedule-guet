package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import org.koin.core.annotation.Single
import java.net.HttpURLConnection
import java.net.URI

/** 查询只使用当前登录用户的 Cookie；不提交评教、选退课或学籍修改。 */
@Single
class GuetAcademicQueryClient {
    /** Verify an existing school-origin WebView session against the signed-in student's identity
     * before it may be used for any read-only query. No cookies leave the school origin. */
    suspend fun matchesStudent(host: String, cookie: String, username: String): Boolean = withContext(Dispatchers.IO) {
        if (cookie.isBlank() || username.isBlank()) return@withContext false
        try {
            val base = academicOrigin(host)
            GuetAcademicParser.studentId(get(base, "student/for-std/student-info", cookie), username)
            true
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
            // Apply the same student-identity check to every read-only feature, including
            // the native LDAP fallback path and endpoints that do not need a student ID.
            val studentId = GuetAcademicParser.studentId(
                get(base, "student/for-std/student-info", cookie), username)
            val entries = when (feature) {
                GuetAcademicFeature.GRADES, GuetAcademicFeature.TRAINING_PLAN -> {
                    if (feature == GuetAcademicFeature.GRADES) {
                        GuetAcademicParser.grades(get(base, "student/for-std/grade/sheet/info/$studentId", cookie))
                    } else {
                        GuetAcademicParser.trainingPlan(get(base,
                            "student/for-std/program/root-module-json/$studentId?showReferenceCourse=1", cookie))
                    }
                }
                GuetAcademicFeature.SELECTED_COURSES -> {
                    val html = get(base, "student/for-std/course-table", cookie)
                    val semesters = GuetAcademicParser.semesters(html)
                    if (requestedSemesterId == null && semesters.isNotEmpty()) {
                        return@withContext GuetAcademicResult(feature, true, "请选择要查询的学期", semesters = semesters)
                    }
                    val semesterId = requestedSemesterId?.also { id ->
                        require(semesters.any { it.id == id }) { "所选学期不在当前教务页面列表中，请重新获取学期" }
                    } ?: GuetAcademicParser.currentSemesterId(html)
                    GuetAcademicParser.selectedCourses(get(base,
                        GuetAcademicParser.selectedCoursePath(html, semesterId), cookie))
                }
                GuetAcademicFeature.LEVEL_SCORES, GuetAcademicFeature.MAKEUP_EXAMS -> {
                    // 本实现仅连接本科新版主机，不猜测研究生或第二学位的旧系统会话。
                    require(username.length <= 10) { "当前角色的旧教务查询尚未接入" }
                    if (feature == GuetAcademicFeature.LEVEL_SCORES) {
                        GuetAcademicParser.levelScores(get(base, "student/GetLvlScore?term=", cookie))
                    } else {
                        GuetAcademicParser.makeupExams(get(base, "student/getbk", cookie))
                    }
                }
                GuetAcademicFeature.EXAMS -> {
                    val path = "student/for-std/exam-arrange"
                    val page = get(base, path, cookie)
                    val ids = GuetAcademicParser.examTypeIds(page)
                    if (ids.isEmpty()) GuetAcademicParser.exams(page) else {
                        ids.flatMap { GuetAcademicParser.exams(get(base, "$path/info/$it", cookie)) }.distinct()
                    }
                }
            }
            GuetLog.write("ACADEMIC", "${feature.title}查询完成，记录数=${entries.size}")
            GuetAcademicResult(feature, true,
                if (entries.isEmpty()) "查询成功，系统暂无公布记录" else "已查询 ${entries.size} 条记录", entries)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = GuetAcademicErrors.message(e)
            GuetLog.write("ACADEMIC", "${feature.title}失败：$message")
            GuetAcademicResult(feature, false, "${feature.title}失败：$message")
        }
    }

    /** Require an exact school origin. URI.resolve against an attacker-supplied path must not
     * turn a credentialed school request into a request to an unrelated same-host path. */
    private fun academicOrigin(host: String): URI {
        val base = URI(host)
        require(base.scheme == "https" && base.host in ALLOWED_HOSTS && base.port == -1 &&
            base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null &&
            (base.rawPath.isNullOrEmpty() || base.rawPath == "/")) { "教务来源不在允许范围" }
        return URI("https://${base.host}/")
    }

    private fun get(base: URI, path: String, cookie: String): String {
        require(cookie.isNotBlank()) { "会话已过期，请重新登录" }
        var uri = base.resolve(path)
        repeat(4) { attempt ->
            require(uri.scheme == "https" && uri.host == base.host && uri.port == base.port &&
                uri.rawUserInfo == null) {
                "请求或跳转离开当前教务主机，已停止（不外发会话）"
            }
            val conn = uri.toURL().openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 12_000
                conn.readTimeout = 20_000
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Cookie", cookie)
                conn.setRequestProperty("Accept", "application/json, text/html, */*")
                val code = conn.responseCode
                // 不记录学号、成绩、响应正文和 Cookie。
                val safePath = uri.path.replace(Regex("/[0-9]+(?=/|$)"), "/{id}")
                GuetLog.write("ACADEMIC", "GET $safePath HTTP=$code")
                if (code in 300..399) {
                    check(attempt < 3) { "教务跳转次数过多" }
                    val location = conn.getHeaderField("Location") ?: error("重定向缺少地址")
                    val next = uri.resolve(location)
                    check(!Regex("authserver|/ldap/login|/sso/login").containsMatchIn(next.path)) { "会话已过期，请重新登录" }
                    uri = next
                } else {
                    check(code == 200) { "教务返回 HTTP $code" }
                    val body = conn.inputStream.use { stream ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            check(output.size() + count <= MAX_RESPONSE_BYTES) { "响应过大，已停止解析" }
                            output.write(buffer, 0, count)
                        }
                        output.toString("UTF-8")
                    }
                    check(!Regex("pwdEncryptSalt|<title>[^<]*统一身份认证", RegexOption.IGNORE_CASE).containsMatchIn(body)) {
                        "会话已过期，请重新登录"
                    }
                    return body
                }
            } finally {
                conn.disconnect()
            }
        }
        error("教务跳转次数过多")
    }

    private companion object {
        val ALLOWED_HOSTS = setOf("bkjwtest.guet.edu.cn", "bkjw.guet.edu.cn")
        const val MAX_RESPONSE_BYTES = 4 * 1024 * 1024
    }
}
