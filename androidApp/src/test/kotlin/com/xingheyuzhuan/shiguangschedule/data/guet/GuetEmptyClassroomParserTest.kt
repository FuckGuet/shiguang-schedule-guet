package com.xingheyuzhuan.shiguangschedule.data.guet

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class GuetEmptyClassroomParserTest {
    @Test fun parseOptionsExtractsSelectsAndSkipsPlaceholders() {
        val html = """
            <select id="campusId">
              <option value="">请选择校区</option>
              <option value="1">花江校区</option>
              <option value="2">金鸡岭校区</option>
            </select>
            <select id="buildingId">
              <option value="0">全部</option>
              <option value="11">第十一教学楼</option>
            </select>
            <select id="roomType">
              <option value="5">多媒体教室</option>
            </select>
        """.trimIndent()
        val (campuses, buildings, types) = GuetEmptyClassroomParser.parseOptions(html)
        assertEquals(listOf(GuetCampusOption("1", "花江校区"), GuetCampusOption("2", "金鸡岭校区")), campuses)
        assertEquals(listOf(GuetBuildingOption("11", "第十一教学楼")), buildings)
        assertEquals(listOf(GuetRoomTypeOption("5", "多媒体教室")), types)
    }

    @Test fun parseOptionsAndUnitsFromInlineScriptMatchesRealPageFormat() {
        val html = """
            <script>
              var _units = [
                {'name':'1','time':'08:25-09:10','value':'1'},
                {'name':'4','time':'11:15-12:00','value':'4'},
                {'name':'\u4E2D\u5348','time':'12:30-14:00','value':'5'},
                {'name':'5','time':'14:30-15:15','value':'6'},
                {'name':'6','time':'15:20-16:05','value':'7'},
                {'name':'11','time':'21:20-22:05','value':'12'}
              ];
              var _campusList = [{'text':'\u82B1\u6C5F\u6821\u533A','value':3}];
              var _roomTypeList = [{'text':'\u666E\u901A','value':1},{'text':'\u7535\u6559\u5BA4','value':2}];
            </script>
        """.trimIndent()
        val (campuses, _, types) = GuetEmptyClassroomParser.parseOptions(html)
        assertEquals(listOf(GuetCampusOption("3", "花江校区")), campuses)
        assertEquals(listOf(GuetRoomTypeOption("1", "普通"), GuetRoomTypeOption("2", "电教室")), types)

        val unitMap = GuetEmptyClassroomParser.parseUnits(html)
        assertEquals("1", unitMap["1"])
        assertEquals("4", unitMap["4"])
        assertEquals("5", unitMap["中午"])
        assertEquals("6", unitMap["5"])
        assertEquals("12", unitMap["11"])
    }

    @Test fun parseUnitsJsonExtractsCampusUnits() {
        val raw = """[{"name":"1","value":"1"},{"name":"5","value":"6"},{"name":"11","value":"12"}]"""
        val map = GuetEmptyClassroomParser.parseUnitsJson(raw)
        assertEquals(mapOf("1" to "1", "5" to "6", "11" to "12"), map)
    }

    @Test fun parseBuildingsSupportsWrappedAndArrayFormats() {
        val wrapped = """{"data":{"buildings":[{"id":11,"nameZh":"第十一教学楼","code":"11J"}]}}"""
        val list = GuetEmptyClassroomParser.parseBuildings(wrapped)
        assertEquals(1, list.size)
        assertEquals("11", list[0].id)
        assertEquals("第十一教学楼", list[0].name)

        val direct = """[{"id":17,"name":"第十七教学楼"}]"""
        assertEquals("17", GuetEmptyClassroomParser.parseBuildings(direct).single().id)
    }

    @Test fun buildFreeListPayloadMatchesOfficialProtocol() {
        val raw = GuetEmptyClassroomParser.buildFreeListPayload(
            request = GuetClassroomQueryRequest(
                campusId = "3",
                buildingId = null,
                roomTypeId = null,
                date = "2026-12-24",
                units = listOf(6, 5),
                minSeats = null
            ),
            unitNameToValue = mapOf("5" to "6", "6" to "7")
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("3", obj["campusId"]!!.jsonPrimitive.content)
        assertEquals("", obj["buildingId"]!!.jsonPrimitive.content)
        assertEquals("", obj["roomId"]!!.jsonPrimitive.content)
        assertNull(obj["roomType"])
        assertEquals("", obj["seatsForLessonGte"]!!.jsonPrimitive.content)
        assertEquals("false", obj["hasDataPermission"]!!.jsonPrimitive.content)

        val seg = obj["dateTimeSegmentCmd"]!!.jsonObject
        assertEquals("2026-12-24", seg["startDateTime"]!!.jsonPrimitive.content)
        assertEquals("2026-12-24", seg["endDateTime"]!!.jsonPrimitive.content)
        assertEquals("", seg["startTime"]!!.jsonPrimitive.content)
        assertEquals("", seg["endTime"]!!.jsonPrimitive.content)
        assertTrue(seg["weekdays"]!!.jsonArray.isEmpty())
        assertEquals(listOf("6", "7"), seg["units"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertNull(seg["weeks"])
        assertNull(seg["startDate"])
        assertNull(seg["endDate"])
    }

    @Test fun buildFreeListPayloadUsesNumericRoomTypeAndDefaultUnitOffset() {
        val raw = GuetEmptyClassroomParser.buildFreeListPayload(
            GuetClassroomQueryRequest(
                campusId = "3",
                buildingId = "9",
                roomTypeId = "2",
                date = "2026-12-24",
                units = listOf(3, 5, 11),
                minSeats = 60
            )
        )
        val obj = Json.parseToJsonElement(raw).jsonObject
        assertEquals("9", obj["buildingId"]!!.jsonPrimitive.content)
        assertEquals("2", obj["roomType"]!!.jsonPrimitive.content)
        assertEquals("60", obj["seatsForLessonGte"]!!.jsonPrimitive.content)
        val units = obj["dateTimeSegmentCmd"]!!.jsonObject["units"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("3", "6", "12"), units)
    }

    @Test fun parseFreeRoomsHandlesNestedBuildingCampusAndSortsByName() {
        val raw = """{
            "roomList": [
                {"nameZh":"11202","code":"R2","building":{"nameZh":"第十一教学楼","campus":{"nameZh":"花江校区"}},"floor":2,"seatsForLesson":80,"roomType":{"nameZh":"普通"}},
                {"nameZh":"11101","code":"R1","building":{"nameZh":"第十一教学楼","campus":{"nameZh":"花江校区"}},"floor":1,"seatsForLesson":120,"roomType":{"nameZh":"电教室"}}
            ]
        }""".trimIndent()
        val rooms = GuetEmptyClassroomParser.parseFreeRooms(raw)
        assertEquals(2, rooms.size)
        assertEquals("11101", rooms[0].name)
        assertEquals("花江校区", rooms[0].campus)
        assertEquals("第十一教学楼", rooms[0].building)
        assertEquals("120", rooms[0].seats)
        assertEquals("电教室", rooms[0].roomType)
        assertEquals("11202", rooms[1].name)
    }

    @Test(expected = IllegalStateException::class)
    fun parseFreeRoomsFailsClosedOnUnexpectedShape() {
        GuetEmptyClassroomParser.parseFreeRooms("""{"error":"unauthorized"}""")
    }

    @Test(expected = IllegalArgumentException::class)
    fun buildFreeListPayloadRejectsEmptyUnits() {
        GuetEmptyClassroomParser.buildFreeListPayload(
            GuetClassroomQueryRequest("3", null, null, "2026-12-23", emptyList())
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun buildFreeListPayloadRejectsMissingCampus() {
        GuetEmptyClassroomParser.buildFreeListPayload(
            GuetClassroomQueryRequest(null, null, null, "2026-12-23", listOf(1, 2))
        )
    }
}
