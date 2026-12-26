package com.xingheyuzhuan.shiguangschedule.data.guet

data class GuetCampusOption(val id: String, val name: String)
data class GuetBuildingOption(val id: String, val name: String, val code: String = "")
data class GuetRoomTypeOption(val id: String, val name: String)

data class GuetClassroomOptionsResult(
    val ok: Boolean,
    val message: String,
    val campuses: List<GuetCampusOption> = emptyList(),
    val buildings: List<GuetBuildingOption> = emptyList(),
    val roomTypes: List<GuetRoomTypeOption> = emptyList(),
    val needCaptcha: Boolean = false
)

data class GuetClassroomQueryRequest(
    val campusId: String?,
    val buildingId: String?,
    val roomTypeId: String?,
    val date: String,
    val units: List<Int>,
    val minSeats: Int? = null
)

data class GuetFreeClassroom(
    val name: String,
    val code: String = "",
    val building: String = "",
    val campus: String = "",
    val floor: String = "",
    val seats: String = "",
    val roomType: String = ""
)

data class GuetClassroomQueryResult(
    val ok: Boolean,
    val message: String,
    val rooms: List<GuetFreeClassroom> = emptyList(),
    val needCaptcha: Boolean = false
)
