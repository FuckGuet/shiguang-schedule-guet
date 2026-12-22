package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.*
import org.jsoup.Jsoup

/** 桂电本科教务空教室只读接口解析器与请求体构造器。 */
internal object GuetEmptyClassroomParser {
    private val json = Json { ignoreUnknownKeys = true }

    private fun JsonObject.text(key: String): String {
        val el = get(key) ?: return ""
        return when (el) {
            is JsonPrimitive -> el.contentOrNull.orEmpty().trim()
            is JsonObject -> el.text("nameZh").ifBlank { el.text("name") }.ifBlank { el.text("textZh") }.ifBlank { el.text("text") }
            else -> ""
        }
    }

    /** 从 student/for-std/room-free 页面 HTML 提取校区、教学楼、教室类型选项。 */
    fun parseOptions(html: String): Triple<List<GuetCampusOption>, List<GuetBuildingOption>, List<GuetRoomTypeOption>> {
        val doc = Jsoup.parse(html)

        fun readSelect(selector: String): List<Pair<String, String>> =
            doc.select(selector).flatMap { select ->
                select.select("option[value]").mapNotNull { opt ->
                    val v = opt.attr("value").trim()
                    val t = opt.text().trim()
                    if (v.isBlank() || t.isBlank() || t == "全部" || t.contains("请选择")) null else v to t
                }
            }.distinctBy { it.first }

        val campuses = readSelect("select[id*=campus], select[name*=campus]")
            .map { (id, name) -> GuetCampusOption(id, name) }
            .ifEmpty {
                parseNamedJsonArray(doc, listOf("_campusList", "campuses", "campusList"))
                    .map { GuetCampusOption(it.first, it.second) }
            }

        val buildings = readSelect("select[id*=building], select[name*=building]")
            .map { (id, name) -> GuetBuildingOption(id, name) }
            .ifEmpty {
                parseNamedJsonArray(doc, listOf("_buildingList", "buildings", "buildingList"))
                    .map { GuetBuildingOption(it.first, it.second) }
            }

        val roomTypes = readSelect("select[id*=roomType], select[name*=roomType], select[id*=type]")
            .map { (id, name) -> GuetRoomTypeOption(id, name) }
            .ifEmpty {
                parseNamedJsonArray(doc, listOf("_roomTypeList", "roomTypes", "roomTypeList"))
                    .map { GuetRoomTypeOption(it.first, it.second) }
            }

        return Triple(campuses, buildings, roomTypes)
    }

    /** 从 room-free 页面内嵌 _units 变量提取展示节次名到后端 value 的映射（兼容中午时段偏移）。 */
    fun parseUnits(html: String): Map<String, String> {
        val doc = Jsoup.parse(html)
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        val m = Regex("""\b_units\s*[:=]\s*""").find(scripts) ?: return emptyMap()
        val arr = runCatching { GuetPageLiteral(scripts, m.range.last + 1).parse() as? JsonArray }.getOrNull()
            ?: return emptyMap()
        return parseUnitsArray(arr)
    }

    /** 从 student/ws/room-borrow/get-unit-campus 响应 JSON 提取展示节次名到后端 value 的映射。 */
    fun parseUnitsJson(raw: String): Map<String, String> {
        val el = runCatching { json.parseToJsonElement(raw) }.getOrNull() ?: return emptyMap()
        val arr = extractArray(el, listOf("data", "units", "list")) ?: return emptyMap()
        return parseUnitsArray(arr)
    }

    private fun parseUnitsArray(arr: JsonArray): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (item in arr) {
            val obj = item as? JsonObject ?: continue
            val name = obj.text("name").ifBlank { obj.text("text") }
            val value = obj.text("value").ifBlank { obj.text("id") }
            if (name.isNotBlank() && value.isNotBlank()) {
                map[name] = value
            }
        }
        return map
    }

    /** 默认兜底节次映射：花江校区第 5 个槽位为中午，因此第 5–11 节对应 value 6–12。 */
    fun defaultUnitValue(unit: Int): String = if (unit <= 4) unit.toString() else (unit + 1).toString()

    private fun parseNamedJsonArray(doc: org.jsoup.nodes.Document, keys: List<String>): List<Pair<String, String>> {
        val scripts = doc.select("script").joinToString("\n") { it.data() }
        for (key in keys) {
            val m = Regex("""\b$key\s*[:=]\s*""").find(scripts) ?: continue
            val arr = runCatching { GuetPageLiteral(scripts, m.range.last + 1).parse() as? JsonArray }.getOrNull() ?: continue
            val parsed = arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val id = obj.text("id").ifBlank { obj.text("value") }.ifBlank { obj.text("code") }
                val name = obj.text("nameZh").ifBlank { obj.text("name") }.ifBlank { obj.text("text") }
                if (id.isBlank() || name.isBlank()) null else id to name
            }.distinctBy { it.first }
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    /** 解析 student/ws/room/get-buildings 响应（兼容数组及 data/buildings/list 包装）。 */
    fun parseBuildings(raw: String): List<GuetBuildingOption> {
        val el = json.parseToJsonElement(raw)
        val arr = extractArray(el, listOf("data", "buildings", "list", "rows"))
            ?: error("教学楼响应格式异常")
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj.text("id").ifBlank { obj.text("buildingId") }
            val name = obj.text("nameZh").ifBlank { obj.text("name") }.ifBlank { obj.text("buildingName") }
            if (id.isBlank() || name.isBlank()) null
            else GuetBuildingOption(id = id, name = name, code = obj.text("code"))
        }.distinctBy { it.id }
    }

    /** 严格按 room-free.js 协议构造 POST student/ws/room-borrow/free-list 的 JSON 请求体。 */
    fun buildFreeListPayload(
        request: GuetClassroomQueryRequest,
        unitNameToValue: Map<String, String> = emptyMap()
    ): String {
        val campusIdRaw = request.campusId?.trim().orEmpty()
        require(campusIdRaw.isNotEmpty()) { "请先选择校区" }
        val sortedUnits = request.units.filter { it in 1..11 }.distinct().sorted()
        require(sortedUnits.isNotEmpty()) { "请至少选择一个节次" }
        require(request.date.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) { "日期格式无效" }

        val mappedUnits = sortedUnits.map { unit ->
            unitNameToValue[unit.toString()] ?: defaultUnitValue(unit)
        }

        val segment = buildJsonObject {
            put("startDateTime", request.date)
            put("endDateTime", request.date)
            put("startTime", "")
            put("endTime", "")
            putJsonArray("weekdays") {}
            putJsonArray("units") { mappedUnits.forEach { add(it) } }
        }

        return buildJsonObject {
            campusIdRaw.toLongOrNull()?.let { put("campusId", it) } ?: put("campusId", campusIdRaw)
            val bId = request.buildingId?.trim().orEmpty()
            if (bId.isNotEmpty()) {
                bId.toLongOrNull()?.let { put("buildingId", it) } ?: put("buildingId", bId)
            } else {
                put("buildingId", "")
            }
            put("roomId", "")
            request.roomTypeId?.trim()?.takeIf { it.isNotEmpty() }?.let { rt ->
                rt.toLongOrNull()?.let { put("roomType", it) } ?: put("roomType", rt)
            }
            val minSeats = request.minSeats?.takeIf { it > 0 }
            if (minSeats != null) {
                put("seatsForLessonGte", minSeats)
            } else {
                put("seatsForLessonGte", "")
            }
            put("hasDataPermission", false)
            put("dateTimeSegmentCmd", segment)
        }.toString()
    }

    /** 解析 student/ws/room-borrow/free-list 响应（兼容 roomList、data.roomList、data 与顶层数组）。 */
    fun parseFreeRooms(raw: String): List<GuetFreeClassroom> {
        val el = json.parseToJsonElement(raw)
        val arr = extractArray(el, listOf("roomList", "data", "list", "rows"))
            ?: error("空教室响应格式异常")
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val name = obj.text("nameZh").ifBlank { obj.text("name") }.ifBlank { obj.text("roomName") }
                .ifBlank { obj.text("code") }
            if (name.isBlank()) return@mapNotNull null
            val buildingObj = obj["building"] as? JsonObject
            val campus = obj.text("campus")
                .ifBlank { buildingObj?.text("campus").orEmpty() }
                .ifBlank { obj.text("campusName") }
            val seats = obj.text("seatsForLesson").ifBlank { obj.text("seats") }.ifBlank { obj.text("capacity") }
            GuetFreeClassroom(
                name = name,
                code = obj.text("code"),
                building = obj.text("building").ifBlank { obj.text("buildingName") },
                campus = campus,
                floor = obj.text("floor"),
                seats = seats,
                roomType = obj.text("roomType").ifBlank { obj.text("typeName") }
            )
        }.distinctBy { "${it.campus}|${it.building}|${it.name}|${it.code}" }
            .sortedBy { it.name }
    }

    private fun extractArray(el: JsonElement, keys: List<String>): JsonArray? {
        if (el is JsonArray) return el
        if (el !is JsonObject) return null
        for (k in keys) {
            when (val child = el[k]) {
                is JsonArray -> return child
                is JsonObject -> extractArray(child, keys)?.let { return it }
                else -> Unit
            }
        }
        return null
    }
}
