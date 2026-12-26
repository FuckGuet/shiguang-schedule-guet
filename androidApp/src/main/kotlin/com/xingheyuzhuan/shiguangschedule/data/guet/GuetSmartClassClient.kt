package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

internal class SmartClassTokenExpiredException(message: String = "智慧课堂会话已过期") : Exception(message)

/**
 * 桂电智慧课堂（https://classroom.guet.edu.cn，TENANT_ID = 21）同源只读客户端。
 */
internal class GuetSmartClassClient(private val jwt: String) {

    companion object {
        const val ORIGIN = "https://classroom.guet.edu.cn"
        const val HOST = "classroom.guet.edu.cn"
        const val CAS_HOST = "cas.guet.edu.cn"
        const val TENANT_CODE = "21"
        const val CAS_LOGIN_ENTRY =
            "$ORIGIN/casapi/index.php?r=auth/login&forward=https%3A%2F%2Fclassroom.guet.edu.cn%2F&tenant_code=$TENANT_CODE"
        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun getJson(path: String, query: List<Pair<String, String>> = emptyList()): String {
        val qs = if (query.isEmpty()) "" else "?" + query.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        val fullUrl = "$ORIGIN$path$qs"
        val uri = URI(fullUrl)
        require(uri.scheme.equals("https", true) && uri.host.equals(HOST, true)) {
            "禁止非同源智慧课堂请求：${uri.host}"
        }
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Authorization", "Bearer $jwt")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Origin", ORIGIN)
            setRequestProperty("Referer", "$ORIGIN/")
            setRequestProperty("User-Agent", UA)
        }
        return try {
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status == 401 || status == 403 || status in 300..399) {
                throw SmartClassTokenExpiredException("认证状态失效（HTTP $status）")
            }
            if (status !in 200..299) {
                throw IllegalStateException("智慧课堂接口异常（HTTP $status）")
            }
            val code = GuetSmartClassParser.parseCode(body)
            if (GuetSmartClassParser.isTokenExpiredCode(code)) {
                throw SmartClassTokenExpiredException("智慧课堂会话已过期（code=$code）")
            }
            body
        } finally {
            conn.disconnect()
        }
    }

    fun getMyCourseDay(date: String): List<GuetSmartClassCourse> {
        val raw = getJson(
            "/courseapi/v2/course-live/get-my-course-day",
            listOf("day" to date, "search_time" to date, "tenant" to TENANT_CODE)
        )
        return GuetSmartClassParser.parseMyCourseDay(raw, date)
    }

    suspend fun getAllCoursesByDate(date: String): List<GuetSmartClassCourse> = coroutineScope {
        val bootRaw = withContext(Dispatchers.IO) {
            getJson(
                "/courseapi/v2/course-live/search-live-course-list",
                listOf(
                    "need_time_quantum" to "1",
                    "unique_course" to "1",
                    "with_sub_duration" to "1",
                    "with_sub_data" to "1",
                    "search_time" to date,
                    "quantum_id" to "0",
                    "tenant" to TENANT_CODE
                )
            )
        }
        val quantums = GuetSmartClassParser.parseQuantums(bootRaw)
        if (quantums.isEmpty()) {
            return@coroutineScope GuetSmartClassParser.parseLiveCourseList(bootRaw, date, "0")
        }
        val lists = quantums.map { q ->
            async(Dispatchers.IO) {
                runCatching {
                    val raw = getJson(
                        "/courseapi/v2/course-live/search-live-course-list",
                        listOf(
                            "need_time_quantum" to "1",
                            "unique_course" to "1",
                            "with_sub_duration" to "1",
                            "with_sub_data" to "1",
                            "search_time" to date,
                            "quantum_id" to q.id,
                            "tenant" to TENANT_CODE
                        )
                    )
                    GuetSmartClassParser.parseLiveCourseList(raw, date, q.id, q.name, q.timeRange)
                }.getOrDefault(emptyList())
            }
        }.awaitAll()
        val seen = HashSet<String>()
        lists.flatten().filter { c -> seen.add("${c.courseId}-${c.subId}") }
    }

    fun getSubInfoRaw(courseId: String, subId: String): String =
        getJson(
            "/courseapi/v3/portal-home-setting/get-sub-info",
            listOf("course_id" to courseId, "sub_id" to subId)
        )

    fun getAsr(subId: String): List<GuetSmartClassAsrSegment> {
        val raw = getJson(
            "/courseapi/v3/web-socket/search-trans-result",
            listOf("sub_id" to subId, "format" to "json")
        )
        return GuetSmartClassParser.parseAsrResult(raw)
    }

    fun getPpt(courseId: String, subId: String): List<GuetSmartClassPptSlide> {
        val raw = getJson(
            "/pptnote/v1/schedule/search-ppt",
            listOf("course_id" to courseId, "sub_id" to subId, "page" to "1", "per_page" to "500")
        )
        return GuetSmartClassParser.parsePptList(raw)
    }

    /** 并发探测各机位是否真正有流（过滤 404 未推流机位）。 */
    suspend fun probeCameras(cameras: List<GuetSmartClassCamera>): List<GuetSmartClassCamera> = coroutineScope {
        cameras.map { cam ->
            async(Dispatchers.IO) {
                val (ok, code) = probeOneUrl(cam.url, cam.isHls)
                cam.copy(available = ok, probeStatus = code)
            }
        }.awaitAll()
    }

    private fun probeOneUrl(url: String, isHls: Boolean): Pair<Boolean, Int> {
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = if (isHls) "GET" else "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 5_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", "$ORIGIN/")
            }
            try {
                val status = conn.responseCode
                if (isHls) {
                    if (status !in 200..299) return@runCatching false to status
                    val head = conn.inputStream?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                        val buf = CharArray(512)
                        val n = reader.read(buf)
                        if (n > 0) String(buf, 0, n) else ""
                    }.orEmpty()
                    head.contains("#EXTM3U") to status
                } else {
                    (status in 200..299 || status == 206) to status
                }
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false to 0)
    }

    fun downloadImageBytes(url: String): ByteArray? {
        if (!GuetSmartClassParser.isAllowedMediaOrImageUrl(url)) return null
        return runCatching {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 8_000
                readTimeout = 12_000
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Referer", "$ORIGIN/")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.use { input ->
                    val maxBytes = 8 * 1024 * 1024
                    val bytes = input.readBytes()
                    if (bytes.size <= maxBytes) bytes else null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }
}
