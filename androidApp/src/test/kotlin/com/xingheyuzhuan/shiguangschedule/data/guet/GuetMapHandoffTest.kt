package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetMapHandoffTest {
    private val source = "com.guet.shiguangschedule"

    @Test fun rejectsInvalidAndUnlabelledCoordinates() {
        listOf("91", "-91", "NaN", "1e3", "23,33", "", "  ").forEach {
            assertNull(GuetMapCoordinate.parse(it, "110.234", GuetCoordinateSystem.WGS84))
        }
        assertNull(GuetMapCoordinate.parse("24.123", "181", GuetCoordinateSystem.GCJ02))
        assertNull(GuetMapCoordinate.parse("0", "0", GuetCoordinateSystem.BD09LL))
        assertNotNull(GuetMapCoordinate.parse("25.1", "110.2", GuetCoordinateSystem.WGS84))
    }

    @Test fun directCoordinateConstructionCannotBypassMarkerValidation() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, 91.0).forEach { latitude ->
            assertNull(GuetMapHandoff.uri(GuetMapProvider.BAIDU,
                GuetMapCoordinate(latitude, 110.2, GuetCoordinateSystem.BD09LL), "花江", source))
        }
        assertNull(GuetMapHandoff.uri(GuetMapProvider.AMAP,
            GuetMapCoordinate(25.1, -181.0, GuetCoordinateSystem.WGS84), "花江", source))
    }

    @Test fun rejectsUnsafeSourceParameterRatherThanInjectingUriQuery() {
        val point = GuetMapCoordinate.parse("25.1", "110.2", GuetCoordinateSystem.WGS84)!!
        listOf("app&lat=0", "app name", "", "x".repeat(101)).forEach { sourceName ->
            assertNull(GuetMapHandoff.uri(GuetMapProvider.AMAP, point, "花江", sourceName))
            assertNull(GuetMapHandoff.uri(GuetMapProvider.BAIDU, point, "花江", sourceName))
        }
    }

    @Test fun amapMarkerRequiresWgs84OrGcj02AndNeverStartsNavigation() {
        val wgs = GuetMapCoordinate.parse("25.1", "110.2", GuetCoordinateSystem.WGS84)!!
        val gcj = wgs.copy(system = GuetCoordinateSystem.GCJ02)
        val bd = wgs.copy(system = GuetCoordinateSystem.BD09LL)
        assertEquals("androidamap://viewMap?sourceApplication=$source&poiname=%E8%8A%B1%E6%B1%9F&lat=25.1&lon=110.2&dev=1",
            GuetMapHandoff.uri(GuetMapProvider.AMAP, wgs, "花江", source))
        assertTrue(GuetMapHandoff.uri(GuetMapProvider.AMAP, gcj, "花江", source)!!.endsWith("dev=0"))
        assertNull(GuetMapHandoff.uri(GuetMapProvider.AMAP, bd, "花江", source))
    }

    @Test fun baiduMarkerCarriesDeclaredSystemAndEncodedTitleOnly() {
        val point = GuetMapCoordinate.parse("25.1", "110.2", GuetCoordinateSystem.BD09LL)!!
        val uri = GuetMapHandoff.uri(GuetMapProvider.BAIDU, point, "楼&库", source)!!
        assertTrue(uri.startsWith("baidumap://map/marker?location=25.1,110.2"))
        assertTrue(uri.contains("coord_type=bd09ll"))
        assertTrue(uri.contains("title=%E6%A5%BC%26%E5%BA%93"))
        assertFalse(uri.contains("direction"))
        assertTrue(GuetBuildings.entries.all { it.x in 0f..1f && it.y in 0f..1f })
    }
}
