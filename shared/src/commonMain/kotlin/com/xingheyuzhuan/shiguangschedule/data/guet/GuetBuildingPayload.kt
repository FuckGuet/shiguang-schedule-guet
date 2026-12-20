package com.xingheyuzhuan.shiguangschedule.data.guet

/** Only accepts an already-unwrapped GetAllBuildingsResponse protobuf payload.
 * The Campus Circle v2 HTTP envelope, authentication and source coordinate system are unknown.
 * These raw points must not be handed to a map until their CRS is established independently. */
data class GuetRawBuildingPoint(val nameZh: String, val latitude: Double, val longitude: Double)

data class GuetBuildingPayload(val buildings: List<GuetRawBuildingPoint>, val reportedTotal: Long?)

object GuetBuildingPayloadDecoder {
    fun decode(unwrappedPayload: ByteArray): GuetBuildingPayload {
        require(unwrappedPayload.isNotEmpty()) { "楼栋消息为空，不能当作无楼栋" }
        require(unwrappedPayload.size <= 1_048_576) { "楼栋消息超出上限" }
        val wire = Reader(unwrappedPayload)
        val buildings = mutableListOf<GuetRawBuildingPoint>()
        var total: Long? = null
        while (wire.hasNext()) {
            val (field, type) = wire.tag()
            when (field) {
                1 -> {
                    require(type == 2 && buildings.size < 2_000) { "楼栋列表格式或长度无效" }
                    buildings += building(wire.bytes())
                }
                2 -> {
                    require(type == 0 && total == null) { "楼栋总数格式无效" }
                    total = wire.varint().also { require(it >= 0) }
                }
                else -> wire.skip(type)
            }
        }
        return GuetBuildingPayload(buildings, total)
    }

    private fun building(data: ByteArray): GuetRawBuildingPoint {
        val wire = Reader(data)
        var name: String? = null
        var lat: Double? = null
        var lon: Double? = null
        while (wire.hasNext()) {
            val (field, type) = wire.tag()
            when (field) {
                3 -> {
                    require(type == 2 && name == null) { "楼栋名称格式无效" }
                    name = wire.bytes().decodeToString(throwOnInvalidSequence = true)
                        .also { require(it.isNotBlank() && it.length <= 200) }
                }
                11 -> {
                    require(type == 1 && lat == null) { "楼栋纬度格式无效" }
                    lat = Double.fromBits(wire.fixed64())
                }
                12 -> {
                    require(type == 1 && lon == null) { "楼栋经度格式无效" }
                    lon = Double.fromBits(wire.fixed64())
                }
                else -> wire.skip(type)
            }
        }
        val latitude = requireNotNull(lat) { "楼栋缺少纬度" }
        val longitude = requireNotNull(lon) { "楼栋缺少经度" }
        require(latitude.isFinite() && latitude in -90.0..90.0 &&
            longitude.isFinite() && longitude in -180.0..180.0 &&
            (latitude != 0.0 || longitude != 0.0)) { "楼栋坐标无效" }
        return GuetRawBuildingPoint(requireNotNull(name) { "楼栋缺少名称" }, latitude, longitude)
    }

    private class Reader(private val data: ByteArray) {
        private var pos = 0
        fun hasNext() = pos < data.size
        fun varint(): Long {
            var result = 0L
            for (shift in 0..63 step 7) {
                require(pos < data.size) { "protobuf 截断" }
                val b = data[pos++].toInt() and 255
                if (shift == 63) require(b <= 1) { "protobuf 整数溢出" }
                result = result or ((b and 127).toLong() shl shift)
                if (b and 128 == 0) return result
            }
            error("protobuf 整数过长")
        }
        fun tag(): Pair<Int, Int> {
            val key = varint()
            val field = key ushr 3
            require(field in 1..536_870_911 && key and 7L in 0L..5L) { "protobuf 标签无效" }
            return field.toInt() to (key and 7).toInt()
        }
        fun bytes(): ByteArray {
            val size = varint()
            require(size >= 0 && size <= data.size - pos) { "protobuf 长度无效" }
            val end = pos + size.toInt()
            return data.copyOfRange(pos, end).also { pos = end }
        }
        fun fixed64(): Long {
            require(data.size - pos >= 8) { "protobuf 固定宽度字段截断" }
            var value = 0L
            for (shift in 0..56 step 8) value = value or ((data[pos++].toLong() and 255) shl shift)
            return value
        }
        fun skip(type: Int) {
            when (type) {
                0 -> varint()
                1 -> fixed64()
                2 -> bytes()
                5 -> { require(data.size - pos >= 4); pos += 4 }
                else -> error("不支持的 protobuf wire type")
            }
        }
    }
}
