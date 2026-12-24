package com.xingheyuzhuan.shiguangschedule.data.guet

/** First-party GUET undergraduate entrances. Browser login != native import. */
enum class GuetServicePortal(val title: String, val url: String, val hosts: Set<String>) {
    UNDERGRADUATE_CAS(
        "本科统一认证",
        "https://bkjwtest.guet.edu.cn/student/sso/login",
        setOf("bkjwtest.guet.edu.cn", "cas.guet.edu.cn", "identity.guet.edu.cn", "pcportal.guet.edu.cn")
    ),
    UNDERGRADUATE_LDAP(
        "本科独立认证",
        "https://bkjwtest.guet.edu.cn/student/ldap/login",
        setOf("bkjwtest.guet.edu.cn")
    ),
    ELECTRICITY_PAYMENT(
        "学校电费充值",
        "https://pay.guet.edu.cn/BuyFlowMiddle/PlaceOrder/%E7%94%B5%E8%B4%B9",
        setOf("pay.guet.edu.cn", "cas.guet.edu.cn", "identity.guet.edu.cn", "pcportal.guet.edu.cn")
    )
}

data class GuetElectricityRecord(val date: String, val remaining: String)
data class GuetElectricityResult(val message: String, val records: List<GuetElectricityRecord> = emptyList())
data class GuetElectricitySavedRoom(
    val rawMode: Boolean = false,
    val building: String = "",
    val dorm: String = "",
    val rawRoom: String = ""
)

interface GuetCampusPlatform {
    /** Platform-owned isolated page. No academic credentials or Cookie export is accepted. */
    fun openPortal(portal: GuetServicePortal): Boolean
    /** Runs the school's own verification and then reads electricity XML with a native GET. */
    fun openElectricityQuery(roomCode: String): Boolean
    fun loadSavedElectricityRoom(): GuetElectricitySavedRoom = GuetElectricitySavedRoom()
    fun saveElectricityRoom(room: GuetElectricitySavedRoom) {}
    fun openBuildingSearch(building: GuetBuilding): Boolean
    /** Opens an external map marker; it never starts routing or geocodes a building. */
    fun openCoordinateMarker(provider: GuetMapProvider, coordinate: GuetMapCoordinate, title: String): Boolean
    /** Opens an allowlisted official school HTTPS URL in the system browser without academic cookies. */
    fun openExternalUrl(url: String): Boolean
}

object GuetCampusPlatformRegistry {
    var service: GuetCampusPlatform? = null
}

object GuetElectricityRequest {
    const val HOST = "sdcx.guet.edu.cn"
    const val PATH = "/yktserver/ecardserv/ykt.asmx/GetYDLSByRoomno"
    const val BASE = "http://sdcx.guet.edu.cn"
    fun queryUrl(code: String): String {
        require(validCode(code))
        return "$BASE$PATH?roomno=$code&n=10"
    }
    // Full source-system room code only: the original campus-specific exception lists are not verified.
    fun validCode(code: String): Boolean = code.length in 1..32 &&
        code.all { it.isLetterOrDigit() && it.code < 128 || it == '-' }
}
