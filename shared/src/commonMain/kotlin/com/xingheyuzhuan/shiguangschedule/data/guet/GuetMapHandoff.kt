package com.xingheyuzhuan.shiguangschedule.data.guet

/** Coordinates are supplied and classified by the user, never inferred from schematic pixels. */
enum class GuetCoordinateSystem(val label: String) {
    WGS84("WGS84 / GPS 原始坐标"),
    GCJ02("GCJ-02 / 高德坐标"),
    BD09LL("BD-09LL / 百度坐标")
}

enum class GuetMapProvider(val label: String) { AMAP("高德地图"), BAIDU("百度地图") }

data class GuetMapCoordinate(val latitude: Double, val longitude: Double, val system: GuetCoordinateSystem) {
    companion object {
        fun parse(latitude: String, longitude: String, system: GuetCoordinateSystem): GuetMapCoordinate? {
            // Reject exponent, locale-dependent decimal commas, invisible characters and signed zero.
            val decimal = Regex("-?[0-9]{1,3}(\\.[0-9]{1,10})?")
            val lat = latitude.trim().takeIf { decimal.matches(it) }?.toDoubleOrNull() ?: return null
            val lon = longitude.trim().takeIf { decimal.matches(it) }?.toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0 || (lat == 0.0 && lon == 0.0)) return null
            return GuetMapCoordinate(lat, lon, system)
        }
    }
}

/** Only pass values in supported coordinate systems; do not invent a BD-09 conversion. */
object GuetMapHandoff {
    fun supported(provider: GuetMapProvider, system: GuetCoordinateSystem): Boolean =
        provider == GuetMapProvider.BAIDU || system != GuetCoordinateSystem.BD09LL

    fun uri(provider: GuetMapProvider, coordinate: GuetMapCoordinate, title: String, source: String): String? {
        // Also validate directly constructed/copied coordinates, not just values from parse().
        if (!coordinate.latitude.isFinite() || !coordinate.longitude.isFinite() ||
            coordinate.latitude !in -90.0..90.0 || coordinate.longitude !in -180.0..180.0 ||
            (coordinate.latitude == 0.0 && coordinate.longitude == 0.0) ||
            !supported(provider, coordinate.system) || title.isBlank() || title.length > 100 ||
            !source.matches(Regex("[A-Za-z0-9._-]{1,100}"))
        ) return null
        val lat = coordinate.latitude.toString()
        val lon = coordinate.longitude.toString()
        return when (provider) {
            GuetMapProvider.AMAP -> {
                val dev = if (coordinate.system == GuetCoordinateSystem.WGS84) 1 else 0
                "androidamap://viewMap?sourceApplication=$source&poiname=${encode(title)}&lat=$lat&lon=$lon&dev=$dev"
            }
            GuetMapProvider.BAIDU -> {
                val type = when (coordinate.system) {
                    GuetCoordinateSystem.WGS84 -> "wgs84"
                    GuetCoordinateSystem.GCJ02 -> "gcj02"
                    GuetCoordinateSystem.BD09LL -> "bd09ll"
                }
                "baidumap://map/marker?location=$lat,$lon&title=${encode(title)}&content=${encode(title)}&coord_type=$type&src=andr.$source"
            }
        }
    }

    private fun encode(value: String): String = buildString {
        value.encodeToByteArray().forEach { byte ->
            val b = byte.toInt() and 0xff
            if (b in 65..90 || b in 97..122 || b in 48..57 || b in listOf(45, 46, 95, 126)) append(b.toChar())
            else { append('%'); append("0123456789ABCDEF"[b ushr 4]); append("0123456789ABCDEF"[b and 15]) }
        }
    }
}
