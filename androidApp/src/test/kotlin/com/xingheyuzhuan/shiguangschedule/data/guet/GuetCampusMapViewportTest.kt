package com.xingheyuzhuan.shiguangschedule.data.guet

import org.junit.Assert.*
import org.junit.Test

class GuetCampusMapViewportTest {
    @Test fun startsFittedAndCannotPanAtMinimumZoom() {
        val state = GuetCampusMapViewport().transform(1f, 10000f, -10000f, 400f, 800f)
        assertEquals(GuetCampusMapViewport(), state)
    }

    @Test fun clampsZoomAndPanningToActualImageEdges() {
        val state = GuetCampusMapViewport().transform(100f, 10000f, -10000f, 400f, 800f)
        assertEquals(6f, state.scale, 0f)
        assertEquals(1000f, state.x, 0.001f)
        val expectedY = (4609f * (400f / 3981f) * 6f - 800f) / 2f
        assertEquals(-expectedY, state.y, 0.001f)
    }

    @Test fun zoomingBackToFitRecentersTheImage() {
        val zoomed = GuetCampusMapViewport().transform(3f, 300f, 300f, 400f, 800f)
        assertEquals(GuetCampusMapViewport(), zoomed.transform(0.01f, 0f, 0f, 400f, 800f))
    }

    @Test fun landscapeViewportUsesHeightLimitedImageBounds() {
        val fitted = GuetCampusMapViewport().transform(1f, 500f, 500f, 1000f, 400f)
        assertEquals(GuetCampusMapViewport(), fitted)
        val zoomed = fitted.transform(2f, 500f, 500f, 1000f, 400f)
        assertEquals(0f, zoomed.x, 0f)
        assertEquals(200f, zoomed.y, 0.001f)
    }

    @Test fun invalidGesturesAndEmptyViewportsDoNotCorruptState() {
        val state = GuetCampusMapViewport()
        listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY).forEach {
            assertEquals(state, state.transform(it, 0f, 0f, 400f, 800f))
        }
        assertEquals(state, state.transform(2f, Float.NaN, 0f, 400f, 800f))
        assertEquals(state, state.transform(2f, 0f, 0f, 0f, 800f))
    }

    @Test fun directorySeparatesOfflineMapAndApproximateBuildingIndex() {
        val services = GuetCampusServices.entries.associateBy { it.title }
        assertEquals(GuetCampusAction.CAMPUS_MAP, services.getValue("校园地图").action)
        assertEquals(GuetCampusAction.BUILDING_NAVIGATION, services.getValue("楼栋导航").action)
        assertTrue(services.getValue("校园地图").status.contains(GuetCampusMapViewport.DATA_DATE))
        assertTrue(services.getValue("校园地图").detail.contains("不是实时地图"))
    }

    @Test fun buildingIndexSearchAndFocusStayWithinMapModel() {
        assertTrue(GuetBuildings.search("一教").any { it.name == "第一教学楼" })
        assertTrue(GuetBuildings.search("图书馆").any { it.name == "图书馆" })
        assertTrue(GuetBuildings.search("不存在").isEmpty())
        val building = GuetBuildings.entries.first()
        val focused = GuetBuildings.focus(building, 400f, 800f)
        assertTrue(focused.scale > 1f)
        assertEquals(GuetCampusMapViewport(), GuetBuildings.focus(building, 0f, 0f))
        assertTrue(GuetBuildings.entries.all { it.x in 0f..1f && it.y in 0f..1f })
    }
}
