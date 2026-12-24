package com.xingheyuzhuan.shiguangschedule.data.guet

import com.xingheyuzhuan.shiguangschedule.data.guet.GuetAcademicHttp.academicOrigin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** 本科教务空教室原生只读 API 客户端（严格同源 HTTPS，不记录 Cookie/学号）。 */
@Single
class GuetEmptyClassroomClient {
    private val defaultCampuses = ConcurrentHashMap<String, String>()
    private val unitMaps = ConcurrentHashMap<String, Map<String, String>>()

    suspend fun loadOptions(host: String, cookie: String): GuetClassroomOptionsResult = withContext(Dispatchers.IO) {
        try {
            val base = academicOrigin(host)
            val htmlResp = request(base, "GET", "student/for-std/room-free", cookie)
            check(htmlResp.code == 200) { "教务返回 HTTP ${htmlResp.code}" }
            var (campuses, buildings, roomTypes) = GuetEmptyClassroomParser.parseOptions(htmlResp.body)
            val parsedUnits = GuetEmptyClassroomParser.parseUnits(htmlResp.body)
            val firstCampus = campuses.firstOrNull()?.id
            if (firstCampus.isNullOrBlank()) {
                defaultCampuses.remove(base.host)
            } else {
                defaultCampuses[base.host] = firstCampus
                if (parsedUnits.isNotEmpty()) unitMaps["${base.host}|$firstCampus"] = parsedUnits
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
                "筛选项加载完成：校区=${campuses.size} 楼栋=${buildings.size} 类型=${roomTypes.size} 节次映射=${unitMaps["${base.host}|$firstCampus"]?.size ?: 0}"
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
            val campusId = req.campusId?.takeIf { it.isNotBlank() }
                ?: defaultCampuses[base.host]
                ?: loadOptions(host, cookie).campuses.firstOrNull()?.id
            require(!campusId.isNullOrBlank()) { "请先选择校区" }
            val key = "${base.host}|$campusId"
            if (unitMaps[key] == null) refreshUnitMap(base, cookie, campusId)
            val payload = GuetEmptyClassroomParser.buildFreeListPayload(req.copy(campusId = campusId), unitMaps[key].orEmpty())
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
            ?.let { unitMaps["${base.host}|$campusId"] = it }
    }

    private fun request(
        base: URI,
        method: String,
        path: String,
        cookie: String,
        jsonBody: String? = null
    ) = GuetAcademicHttp.request(
        base, method, path, cookie,
        extraHeaders = mapOf("X-Requested-With" to "XMLHttpRequest"),
        jsonBody = jsonBody,
        logTag = "CLASSROOM"
    )
}
