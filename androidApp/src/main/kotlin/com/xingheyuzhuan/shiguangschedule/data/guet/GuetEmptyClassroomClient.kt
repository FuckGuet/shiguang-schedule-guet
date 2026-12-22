package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

/** 本科教务空教室原生只读 API 客户端（严格同源 HTTPS，不记录 Cookie/学号）。 */
@Single
class GuetEmptyClassroomClient {
    private data class HttpResp(val code: Int, val body: String)

    @Volatile
    private var cachedDefaultCampusId: String? = null

    @Volatile
    private var cachedUnitMap: Map<String, String> = emptyMap()

    suspend fun loadOptions(host: String, cookie: String): GuetClassroomOptionsResult = withContext(Dispatchers.IO) {
        try {
            val base = academicOrigin(host)
            val htmlResp = request(base, "GET", "student/for-std/room-free", cookie)
            check(htmlResp.code == 200) { "教务返回 HTTP ${htmlResp.code}" }
            var (campuses, buildings, roomTypes) = GuetEmptyClassroomParser.parseOptions(htmlResp.body)
            val parsedUnits = GuetEmptyClassroomParser.parseUnits(htmlResp.body)
            if (parsedUnits.isNotEmpty()) {
                cachedUnitMap = parsedUnits
            }
            val firstCampus = campuses.firstOrNull()?.id
            cachedDefaultCampusId = firstCampus

            if (!firstCampus.isNullOrBlank()) {
                refreshUnitMap(base, cookie, firstCampus)
            }
            if (buildings.isEmpty()) {
                val bQuery = buildString {
                    append("student/ws/room/get-buildings?hasDataPermission=false")
                    if (!firstCampus.isNullOrBlank()) {
                        append("&campusId=").append(URLEncoder.encode(firstCampus, "UTF-8"))
                    }
                }
                runCatching { request(base, "GET", bQuery, cookie) }
                    .getOrNull()?.takeIf { it.code == 200 }
                    ?.let { resp -> runCatching { GuetEmptyClassroomParser.parseBuildings(resp.body) }.getOrNull() }
                    ?.let { buildings = it }
            }
            GuetLog.write(
                "CLASSROOM",
                "筛选项加载完成：校区=${campuses.size} 楼栋=${buildings.size} 类型=${roomTypes.size} 节次映射=${cachedUnitMap.size}"
            )
            GuetClassroomOptionsResult(
                ok = true,
                message = if (campuses.isEmpty() && buildings.isEmpty()) {
                    "已连接空教室服务，可直接选择日期和节次查询"
                } else {
                    "已加载筛选项"
                },
                campuses = campuses,
                buildings = buildings,
                roomTypes = roomTypes
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = GuetAcademicErrors.message(e)
            GuetLog.write("CLASSROOM", "加载筛选项失败：$msg")
            GuetClassroomOptionsResult(false, "加载筛选项失败：$msg")
        }
    }

    suspend fun loadBuildings(host: String, cookie: String, campusId: String): List<GuetBuildingOption> =
        withContext(Dispatchers.IO) {
            val base = academicOrigin(host)
            refreshUnitMap(base, cookie, campusId)
            val path = "student/ws/room/get-buildings?campusId=${URLEncoder.encode(campusId, "UTF-8")}&hasDataPermission=false"
            val resp = request(base, "GET", path, cookie)
            check(resp.code == 200) { "获取教学楼失败（HTTP ${resp.code}）" }
            GuetEmptyClassroomParser.parseBuildings(resp.body)
        }

    suspend fun queryFreeRooms(
        host: String,
        cookie: String,
        req: GuetClassroomQueryRequest
    ): GuetClassroomQueryResult = withContext(Dispatchers.IO) {
        try {
            val base = academicOrigin(host)
            var effectiveCampusId = req.campusId?.takeIf { it.isNotBlank() } ?: cachedDefaultCampusId
            if (effectiveCampusId.isNullOrBlank() || cachedUnitMap.isEmpty()) {
                val opts = loadOptions(host, cookie)
                if (effectiveCampusId.isNullOrBlank()) {
                    effectiveCampusId = opts.campuses.firstOrNull()?.id ?: cachedDefaultCampusId
                }
            }
            val effectiveReq = if (req.campusId.isNullOrBlank() && !effectiveCampusId.isNullOrBlank()) {
                req.copy(campusId = effectiveCampusId)
            } else {
                req
            }
            val payload = GuetEmptyClassroomParser.buildFreeListPayload(effectiveReq, cachedUnitMap)
            val resp = request(
                base = base,
                method = "POST",
                path = "student/ws/room-borrow/free-list",
                cookie = cookie,
                jsonBody = payload
            )
            check(resp.code == 200) { "空教室接口返回 HTTP ${resp.code}" }
            val rooms = GuetEmptyClassroomParser.parseFreeRooms(resp.body)
            GuetLog.write("CLASSROOM", "查询完成，空闲教室=${rooms.size}")
            GuetClassroomQueryResult(
                ok = true,
                message = if (rooms.isEmpty()) "当前条件下暂无空闲教室" else "共找到 ${rooms.size} 间空闲教室",
                rooms = rooms
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = GuetAcademicErrors.message(e)
            GuetLog.write("CLASSROOM", "查询失败：$msg")
            GuetClassroomQueryResult(false, "空教室查询失败：$msg")
        }
    }

    private fun refreshUnitMap(base: URI, cookie: String, campusId: String) {
        val path = "student/ws/room-borrow/get-unit-campus?campusId=${URLEncoder.encode(campusId, "UTF-8")}"
        runCatching { request(base, "GET", path, cookie) }
            .getOrNull()?.takeIf { it.code == 200 }
            ?.let { GuetEmptyClassroomParser.parseUnitsJson(it.body) }
            ?.takeIf { it.isNotEmpty() }
            ?.let { cachedUnitMap = it }
    }

    private fun academicOrigin(host: String): URI {
        val base = URI(host)
        require(base.scheme == "https" && base.host in ALLOWED_HOSTS && base.port == -1 &&
            base.rawUserInfo == null && base.rawQuery == null && base.rawFragment == null &&
            (base.rawPath.isNullOrEmpty() || base.rawPath == "/")) { "教务来源不在允许范围" }
        return URI("https://${base.host}/")
    }

    private fun request(
        base: URI,
        method: String,
        path: String,
        cookie: String,
        jsonBody: String? = null
    ): HttpResp {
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
                conn.setRequestProperty("X-Requested-With", "XMLHttpRequest")
                currentBody?.let { payload ->
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                    conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                val safePath = uri.path.replace(Regex("/[0-9]+(?=/|$)"), "/{id}")
                GuetLog.write("CLASSROOM", "$currentMethod $safePath HTTP=$code")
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
                    return HttpResp(code, body)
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
